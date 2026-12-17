package com.company.catalogsync.service.impl;

import com.company.catalogsync.config.CatalogSyncProperties;
import com.company.catalogsync.entity.SyncRunEntity;
import com.company.catalogsync.enums.RunMode;
import com.company.catalogsync.enums.RunStatus;
import com.company.catalogsync.exception.BusinessException;
import com.company.catalogsync.exception.RunInProgressException;
import com.company.catalogsync.lock.PartnerLock;
import com.company.catalogsync.model.InputFile;
import com.company.catalogsync.model.RunContext;
import com.company.catalogsync.model.RunCounts;
import com.company.catalogsync.model.RunOpenRequest;
import com.company.catalogsync.notification.OutboxWriter;
import com.company.catalogsync.repository.SyncRunRepository;
import com.company.catalogsync.repository.jdbc.RunJdbcRepository;
import com.company.catalogsync.repository.jdbc.StagingJdbcRepository;
import com.company.catalogsync.service.RunService;
import com.company.catalogsync.util.TempFiles;

import lombok.extern.slf4j.Slf4j;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.nio.file.Files;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Opens and finalises runs (the run orchestrator): takes the partner lock, writes the sync_run row,
 * and at the end writes the final status, counts and outbox events in one transaction, then unlocks.
 */
@Service
@Slf4j
public class RunServiceImpl implements RunService {

    private final SyncRunRepository runs;
    private final RunJdbcRepository runJdbc;
    private final StagingJdbcRepository staging;
    private final PartnerLock locks;
    private final OutboxWriter outbox;
    private final TransactionTemplate tx;
    private final MeterRegistry metrics;
    private final String instanceId;
    private final java.util.Map<String, java.util.concurrent.atomic.AtomicLong> lastSuccess = new java.util.concurrent.ConcurrentHashMap<>();

    public RunServiceImpl(SyncRunRepository runs, RunJdbcRepository runJdbc, StagingJdbcRepository staging,
                      PartnerLock locks, OutboxWriter outbox, TransactionTemplate tx, MeterRegistry metrics,
                      CatalogSyncProperties props) {
        this.runs = runs;
        this.runJdbc = runJdbc;
        this.staging = staging;
        this.locks = locks;
        this.outbox = outbox;
        this.tx = tx;
        this.metrics = metrics;
        this.instanceId = props.instanceId();
    }

    /**
     * Takes the partner lock (not for dry runs) and inserts the IN_PROGRESS row.
     *
     * @throws RunInProgressException when another run of the partner holds the lock
     */
    @Override
    public RunContext open(RunOpenRequest req) {
        log.debug("open: partnerCode={}, mode={}, trigger={}, source={}", req.partner().code(), req.mode(), req.trigger(), req.source());
        if (!req.partner().enabled()) {
            throw new BusinessException(422, "PARTNER_DISABLED", "Partner " + req.partner().code() + " is disabled");
        }
        PartnerLock.RunLock lock = null;
        if (req.mode() == RunMode.LOAD) {
            lock = locks.tryLock(req.partner().code()).orElseThrow(() -> {
                metrics.counter("catalog_sync_lock_busy_total", "partner", req.partner().code(),
                        "trigger", req.trigger().dbValue()).increment();
                return new RunInProgressException(req.partner().code(), activeRunId(req.partner().id()).orElse(null));
            });
        }
        try {
            SyncRunEntity run = new SyncRunEntity();
            run.setRunUuid(UUID.randomUUID().toString());
            run.setPartnerId(req.partner().id());
            run.setRunMode(req.mode());
            run.setTriggerType(req.trigger());
            run.setSourceType(req.source());
            run.setTriggeredBy(req.triggeredBy());
            run.setStatus(RunStatus.IN_PROGRESS);
            run.setAttempt(Math.max(1, req.attempt()));
            run.setParentRunId(req.parentRunId());
            run.setIdempotencyKey(req.idempotencyKey());
            run.setInstanceId(instanceId);
            Instant now = Instant.now();
            run.setStartedAt(now);
            run.setHeartbeatAt(now);
            if (req.input() != null) {
                run.setFileName(req.input().fileName());
                run.setFileSize(req.input().size());
                run.setFileHash(req.input().sha256());
            }
            run = runs.saveAndFlush(run);
            RunContext ctx = new RunContext(run.getId(), run.getRunUuid(), req.partner(), req.mode(), req.trigger(),
                    req.source(), req.parentRunId(), run.getRunUuid());
            ctx.lock(lock);
            ctx.input(req.input());
            log.info("Run {} opened for partner {} ({} / {} / {})", run.getRunUuid(), req.partner().code(),
                    req.mode(), req.trigger(), req.source());
            return ctx;
        } catch (RuntimeException e) {
            if (lock != null) {
                lock.unlock();
            }
            throw e;
        }
    }

    @Override
    public Optional<String> activeRunId(Long partnerId) {
        log.debug("activeRunId: partnerId={}", partnerId);
        Optional<String> result = runs.findFirstByPartnerIdAndStatusAndRunModeOrderByStartedAtDesc(partnerId, RunStatus.IN_PROGRESS, RunMode.LOAD)
                .map(SyncRunEntity::getRunUuid);
        log.debug("activeRunId: partnerId={}, activeRunId={}", partnerId, result.orElse(null));
        return result;
    }

    @Override
    public void heartbeat(RunContext ctx) {
        log.debug("heartbeat: runId={}", ctx.runUuid());
        runJdbc.heartbeat(ctx.runId());
    }

    /** Records the run's input details once known (API downloads, retries). */
    @Override
    public void recordInput(RunContext ctx) {
        log.debug("recordInput: runId={}", ctx.runUuid());
        tx.executeWithoutResult(s -> runs.findById(ctx.runId()).ifPresent(run -> {
            InputFile in = ctx.input();
            if (in != null) {
                run.setFileName(in.fileName());
                run.setFileSize(in.size());
                run.setFileHash(in.sha256());
            }
            run.setRawLocation(ctx.rawLocation());
        }));
        log.debug("recordInput: runId={} recorded", ctx.runUuid());
    }

    /**
     * Writes the decided outcome with counts and outbox events in one transaction, then releases the
     * lock and runs completion callbacks. Safe to call once per run.
     */
    @Override
    public RunContext finish(RunContext ctx) {
        log.debug("finish: runId={}, outcome={}", ctx.runUuid(), ctx.outcome());
        if (!ctx.isDecided()) {
            throw new IllegalStateException("Run " + ctx.runUuid() + " has no outcome");
        }
        try {
            SyncRunEntity saved = tx.execute(s -> {
                SyncRunEntity run = runs.findById(ctx.runId()).orElseThrow();
                run.setStatus(run.getStatus().moveTo(ctx.outcome()));
                RunCounts c = ctx.counts();
                run.setTotalCount(c.total);
                run.setValidCount(c.valid);
                run.setRejectedCount(c.rejected);
                run.setInsertedCount(c.inserted);
                run.setUpdatedCount(c.updated);
                run.setUnchangedCount(c.unchanged);
                run.setDeactivatedCount(c.deactivated);
                run.setRejectRatio(ctx.rejectRatio());
                run.setErrorCode(ctx.errorCode());
                if (ctx.decidedBy() != null) {
                    run.setDecidedBy(ctx.decidedBy());
                    run.setDecidedAt(Instant.now());
                }
                run.setErrorMessage(truncate(ctx.errorMessage()));
                if (ctx.rawLocation() != null) {
                    run.setRawLocation(ctx.rawLocation());
                }
                Instant now = Instant.now();
                run.setHeartbeatAt(now);
                run.setFinishedAt(now);
                if (ctx.mode() == RunMode.LOAD && run.getFileHash() != null && !ctx.isApproval()
                        && ctx.outcome().recordsFileHash()) {
                    runJdbc.recordIngestedFile(run.getPartnerId(), run.getFileHash(), run.getFileName(), run.getId());
                }
                if (ctx.outcome() == RunStatus.FAILED || ctx.outcome() == RunStatus.REJECTED_FILE) {
                    staging.deleteRun(run.getId());
                }
                runs.flush();
                outbox.writeRunEvents(run, ctx.partner());
                return run;
            });
            record(ctx, saved);
            log.info("Run {} finished: {} (total={}, rejected={}, inserted={}, updated={}, unchanged={}, deactivated={})",
                    ctx.runUuid(), ctx.outcome(), ctx.counts().total, ctx.counts().rejected, ctx.counts().inserted,
                    ctx.counts().updated, ctx.counts().unchanged, ctx.counts().deactivated);
            return ctx;
        } finally {
            release(ctx);
        }
    }

    /** Marks the run FAILED (used by the error channel and crash recovery). */
    @Override
    public RunContext fail(RunContext ctx, String code, String message) {
        log.debug("fail: runId={}, code={}", ctx.runUuid(), code);
        ctx.decide(RunStatus.FAILED, code, message);
        try {
            return finish(ctx);
        } catch (RuntimeException e) {
            log.error("Could not record failure of run {}", ctx.runUuid(), e);
            return ctx;
        }
    }

    private void release(RunContext ctx) {
        if (ctx.lock() != null) {
            try {
                ctx.lock().unlock();
            } catch (RuntimeException e) {
                log.warn("Could not release lock of run {}: {}", ctx.runUuid(), e.getMessage());
            }
            ctx.lock(null);
        }
        // Source files (folder, S3) go to processed/ when their rows were read, even with rejects or a quarantine,
        // and to error/ when the whole file was refused (F-HEADER, F-ENCODING, ...) or the run failed.
        boolean processed = ctx.outcome() != null && ctx.outcome() != RunStatus.FAILED
                && ctx.outcome() != RunStatus.REJECTED_FILE;
        for (var callback : ctx.completionCallbacks()) {
            try {
                callback.accept(processed);
            } catch (RuntimeException e) {
                log.warn("Completion callback of run {} failed: {}", ctx.runUuid(), e.getMessage());
            }
        }
        if (ctx.input() != null && ctx.input().path() != null && ctx.input().path().startsWith(TempFiles.ROOT)) {
            try {
                Files.deleteIfExists(ctx.input().path());
            } catch (IOException e) {
                log.debug("Temp file not deleted: {}", ctx.input().path());
            }
        }
    }

    private void record(RunContext ctx, SyncRunEntity run) {
        String partner = ctx.partner().code();
        metrics.counter("catalog_sync_runs_total", "partner", partner, "source", ctx.source().dbValue(),
                "trigger", ctx.trigger().dbValue(), "status", ctx.outcome().dbValue()).increment();
        if (run.getStartedAt() != null) {
            Timer.builder("catalog_sync_run_duration_seconds").tag("partner", partner).tag("source", ctx.source().dbValue())
                    .publishPercentileHistogram().register(metrics)
                    .record(Duration.between(run.getStartedAt(), Instant.now()));
        }
        RunCounts c = ctx.counts();
        count(partner, "inserted", c.inserted);
        count(partner, "updated", c.updated);
        count(partner, "unchanged", c.unchanged);
        count(partner, "rejected", c.rejected);
        count(partner, "deactivated", c.deactivated);
        if (ctx.outcome().isLoaded()) {
            lastSuccess.computeIfAbsent(partner, p -> metrics.gauge("catalog_sync_last_success_timestamp",
                    io.micrometer.core.instrument.Tags.of("partner", p), new java.util.concurrent.atomic.AtomicLong()))
                    .set(Instant.now().getEpochSecond());
        }
    }

    private void count(String partner, String outcome, int n) {
        if (n > 0) {
            metrics.counter("catalog_sync_records_total", "partner", partner, "outcome", outcome).increment(n);
        }
    }

    private static String truncate(String s) {
        return s == null || s.length() <= 1000 ? s : s.substring(0, 1000);
    }
}
