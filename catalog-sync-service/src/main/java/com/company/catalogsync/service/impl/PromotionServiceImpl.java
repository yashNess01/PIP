package com.company.catalogsync.service.impl;

import com.company.catalogsync.repository.jdbc.StagingJdbcRepository.StagedPayload;
import com.company.catalogsync.repository.jdbc.ProductUpsertJdbcRepository.ProductUpdate;
import com.company.catalogsync.repository.jdbc.ProductUpsertJdbcRepository.PriceChange;
import com.company.catalogsync.repository.jdbc.ProductUpsertJdbcRepository.ExistingProduct;
import com.company.catalogsync.config.CatalogSyncProperties;
import com.company.catalogsync.enums.FeedType;
import com.company.catalogsync.enums.ProductStatus;
import com.company.catalogsync.enums.ReasonCode;
import com.company.catalogsync.enums.RunStatus;
import com.company.catalogsync.enums.SourceType;
import com.company.catalogsync.exception.ConcurrentProductChangeException;
import com.company.catalogsync.model.CanonicalProduct;
import com.company.catalogsync.model.RunContext;
import com.company.catalogsync.repository.jdbc.ProductUpsertJdbcRepository;
import com.company.catalogsync.repository.jdbc.RejectJdbcRepository;
import com.company.catalogsync.repository.jdbc.StagingJdbcRepository;
import com.company.catalogsync.service.PromotionService;
import com.company.catalogsync.service.RunService;
import com.company.catalogsync.util.RunPolicies;

import lombok.extern.slf4j.Slf4j;
import org.springframework.core.retry.RetryException;
import org.springframework.core.retry.RetryPolicy;
import org.springframework.core.retry.RetryTemplate;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Checks the reject threshold and deactivation guard, then promotes staged records into the product
 * table in chunks (each chunk its own transaction). Records are compared by hash, so promoting twice
 * gives the same result and a retry after a crash only changes the remaining work.
 */
@Service
@Slf4j
public class PromotionServiceImpl implements PromotionService {

    private final StagingJdbcRepository staging;
    private final ProductUpsertJdbcRepository products;
    private final RejectJdbcRepository rejects;
    private final RunService runService;
    private final TransactionTemplate tx;
    private final JsonMapper json;
    private final CatalogSyncProperties props;
    private final RetryTemplate chunkRetry;

    public PromotionServiceImpl(StagingJdbcRepository staging, ProductUpsertJdbcRepository products,
                            RejectJdbcRepository rejects, RunService runService, TransactionTemplate tx,
                            JsonMapper json, CatalogSyncProperties props) {
        this.staging = staging;
        this.products = products;
        this.rejects = rejects;
        this.runService = runService;
        this.tx = tx;
        this.json = json;
        this.props = props;
        // Deadlocks, lock wait timeouts and optimistic version clashes: 3 attempts, 200 ms -> 800 ms.
        this.chunkRetry = new RetryTemplate(RetryPolicy.builder()
                .maxRetries(2).delay(Duration.ofMillis(200)).multiplier(4).maxDelay(Duration.ofMillis(800))
                .includes(TransientDataAccessException.class, PessimisticLockingFailureException.class,
                        ConcurrentProductChangeException.class)
                .build());
    }

    /**
     * Decides QUARANTINED or REJECTED_FILE, or promotes and decides SUCCEEDED / COMPLETED_WITH_REJECTS.
     * A person is waiting for an upload, so it goes back to them: too many rejects refuse the file, and up to
     * uploads.confirm-max-pct they confirm the products to switch off themselves. Everything else waits for an admin.
     */
    @Override
    public RunContext promote(RunContext ctx) {
        log.debug("promote: runId={}, total={}, rejected={}", ctx.runUuid(), ctx.counts().total, ctx.counts().rejected);
        BigDecimal ratio = RunPolicies.rejectRatio(ctx.counts().rejected, ctx.counts().total);
        ctx.rejectRatio(ratio);
        boolean deactivates = ctx.partner().feedType() == FeedType.FULL && !ctx.isResubmit();
        boolean upload = ctx.source() == SourceType.UPLOAD;
        if (!ctx.isApproval()) {
            BigDecimal threshold = ctx.partner().rejectThresholdPct() == null
                    ? props.defaults().rejectThresholdPct() : ctx.partner().rejectThresholdPct();
            if (RunPolicies.exceedsThreshold(ratio, threshold)) {
                ctx.decide(upload ? RunStatus.REJECTED_FILE : RunStatus.QUARANTINED, ReasonCode.F_THRESHOLD,
                        ratio.toPlainString() + "% of rows were rejected; the threshold is " + threshold.toPlainString() + "%");
                log.info("promote: runId={} {}, rejectRatio={}%, threshold={}%", ctx.runUuid(), ctx.outcome(), ratio, threshold);
                return ctx;
            }
            if (deactivates) {
                long active = countActive(ctx);
                long missing = staging.countActiveNotInRun(ctx.runId(), ctx.partner().id());
                BigDecimal guard = ctx.partner().deactivationGuardPct() == null
                        ? props.defaults().deactivationGuardPct() : ctx.partner().deactivationGuardPct();
                if (RunPolicies.exceedsDeactivationGuard(missing, active, guard)) {
                    boolean uploaderDecides = upload
                            && RunPolicies.percent(missing, active).compareTo(props.uploads().confirmMaxPct()) <= 0;
                    ctx.decide(RunStatus.QUARANTINED, uploaderDecides ? ReasonCode.F_DEACT_CONFIRM : ReasonCode.F_DEACT_GUARD,
                            "This FULL feed would deactivate " + missing + " of " + active
                                    + " active products, more than the " + guard.toPlainString() + "% guard");
                    log.info("promote: runId={} QUARANTINED by deactivation guard, missing={}, active={}", ctx.runUuid(), missing, active);
                    return ctx;
                }
            }
        }

        int last = 0;
        int batch = props.limits().promoteBatch();
        while (true) {
            List<StagedPayload> page = staging.pageValid(ctx.runId(), last, batch);
            if (page.isEmpty()) {
                break;
            }
            ChunkResult r = promoteChunkWithRetry(ctx, page);
            ctx.counts().inserted += r.inserted;
            ctx.counts().updated += r.updated;
            ctx.counts().unchanged += r.unchanged;
            last = page.getLast().rowNum();
            runService.heartbeat(ctx);
        }
        if (deactivates) {
            ctx.counts().deactivated = tx.execute(s -> products.deactivateNotSeen(ctx.partner().id(), ctx.runId()));
        }
        ctx.decide(ctx.counts().rejected == 0 ? RunStatus.SUCCEEDED : RunStatus.COMPLETED_WITH_REJECTS, (String) null, null);
        log.info("promote: runId={} {}, inserted={}, updated={}, unchanged={}, deactivated={}", ctx.runUuid(), ctx.outcome(),
                ctx.counts().inserted, ctx.counts().updated, ctx.counts().unchanged, ctx.counts().deactivated);
        return ctx;
    }

    private long countActive(RunContext ctx) {
        return products.countActive(ctx.partner().id());
    }

    private ChunkResult promoteChunkWithRetry(RunContext ctx, List<StagedPayload> page) {
        try {
            return chunkRetry.execute(() -> tx.execute(s -> promoteChunk(ctx, page)));
        } catch (RetryException e) {
            Throwable cause = e.getCause() == null ? e : e.getCause();
            if (cause instanceof RuntimeException re) {
                throw re;
            }
            throw new IllegalStateException(cause);
        }
    }

    private ChunkResult promoteChunk(RunContext ctx, List<StagedPayload> page) {
        long partnerId = ctx.partner().id();
        long runId = ctx.runId();
        List<CanonicalProduct> staged = new ArrayList<>(page.size());
        for (StagedPayload p : page) {
            staged.add(json.readValue(p.payloadJson(), CanonicalProduct.class));
        }
        Map<String, ExistingProduct> existing = products.findExisting(partnerId, staged.stream().map(CanonicalProduct::gtin).toList());
        List<ProductUpdate> inserts = new ArrayList<>();
        List<ProductUpdate> updates = new ArrayList<>();
        List<Long> touches = new ArrayList<>();
        List<PriceChange> priceChanges = new ArrayList<>();
        for (int i = 0; i < page.size(); i++) {
            CanonicalProduct p = staged.get(i);
            String hash = page.get(i).hash();
            ExistingProduct e = existing.get(p.gtin());
            if (e == null) {
                inserts.add(new ProductUpdate(p, hash, null));
            } else if (!e.hash().equals(hash) || e.status() == ProductStatus.INACTIVE) {
                updates.add(new ProductUpdate(p, hash, e));
                if (e.mrp().compareTo(p.mrp()) != 0 || e.price().compareTo(p.price()) != 0) {
                    priceChanges.add(new PriceChange(e.id(), e.mrp(), p.mrp(), e.price(), p.price()));
                }
            } else {
                touches.add(e.id());
            }
        }
        products.insertBatch(partnerId, runId, inserts);
        int matched = products.updateBatch(runId, updates);
        if (matched != updates.size()) {
            throw new ConcurrentProductChangeException("Product rows changed concurrently in run " + ctx.runUuid());
        }
        products.touchBatch(runId, touches);
        products.insertPriceHistory(runId, priceChanges);
        if (ctx.isResubmit()) {
            rejects.resolveByStaged(runId, page.getFirst().rowNum(), page.getLast().rowNum());
        }
        log.debug("Run {} promoted chunk: {} new, {} changed, {} unchanged", ctx.runUuid(), inserts.size(), updates.size(), touches.size());
        return new ChunkResult(inserts.size(), updates.size(), touches.size());
    }

    private record ChunkResult(int inserted, int updated, int unchanged) {
    }

}
