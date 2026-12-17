package com.company.catalogsync.service.impl;

import com.company.catalogsync.config.CatalogSyncProperties;
import com.company.catalogsync.entity.SyncRunEntity;
import com.company.catalogsync.enums.ReasonCode;
import com.company.catalogsync.enums.Role;
import com.company.catalogsync.enums.RunMode;
import com.company.catalogsync.enums.RunStatus;
import com.company.catalogsync.enums.SourceType;
import com.company.catalogsync.exception.BusinessException;
import com.company.catalogsync.exception.NotFoundException;
import com.company.catalogsync.exception.RunInProgressException;
import com.company.catalogsync.ingestion.RunExecutor;
import com.company.catalogsync.lock.PartnerLock;
import com.company.catalogsync.model.AccessScope;
import com.company.catalogsync.model.PartnerConfig;
import com.company.catalogsync.model.RunContext;
import com.company.catalogsync.repository.SyncRunRepository;
import com.company.catalogsync.repository.jdbc.RunJdbcRepository;
import com.company.catalogsync.repository.jdbc.StagingJdbcRepository;
import com.company.catalogsync.service.PartnerConfigService;
import com.company.catalogsync.service.PromotionService;
import com.company.catalogsync.service.QuarantineService;
import com.company.catalogsync.service.RunService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.Future;
import java.util.function.Consumer;

/**
 * Decisions on QUARANTINED runs. An ADMIN approves (promotes the valid rows) or discards any of them; the person who
 * uploaded a file confirms or cancels their own upload.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class QuarantineServiceImpl implements QuarantineService {

    private final SyncRunRepository runs;
    private final PartnerConfigService partners;
    private final PartnerLock locks;
    private final PromotionService promotion;
    private final RunService runService;
    private final StagingJdbcRepository staging;
    private final RunJdbcRepository runJdbc;
    private final RunExecutor executor;
    private final CatalogSyncProperties props;

    /** Takes the partner lock and promotes the staged rows in the background. */
    @Override
    public String approve(String runUuid, AccessScope scope) {
        log.debug("approve: runUuid={}", runUuid);
        RunContext ctx = quarantined(runUuid, scope, this::requireStagedRows);
        promoteInBackground(ctx);
        log.info("approve: runUuid={} submitted for promotion", runUuid);
        return ctx.runUuid();
    }

    @Override
    public String confirm(String runUuid, AccessScope scope) {
        log.debug("confirm: runUuid={}", runUuid);
        RunContext ctx = quarantined(runUuid, scope, run -> {
            requireOwnUpload(run, scope);
            requireConfirmable(run);
            requireStagedRows(run);
        });
        Future<?> task = promoteInBackground(ctx);
        log.info("confirm: runUuid={} confirmed by {}", runUuid, scope.principal());
        if (props.uploads().syncResponse() && executor.await(task, props.uploads().syncTimeout()) && !ctx.isDecided()) {
            throw new BusinessException(503, "CONFIRM_FAILED", "The file could not be loaded; confirm it again in a minute");
        }
        return ctx.runUuid();
    }

    @Override
    public String cancel(String runUuid, AccessScope scope) {
        log.debug("cancel: runUuid={}", runUuid);
        drop(quarantined(runUuid, scope, run -> requireOwnUpload(run, scope)), "Cancelled by " + scope.principal());
        log.info("cancel: runUuid={} cancelled by {}", runUuid, scope.principal());
        return runUuid;
    }

    private Future<?> promoteInBackground(RunContext ctx) {
        return executor.submit(ctx.runUuid(), () -> {
            try {
                promotion.promote(ctx);
                runService.finish(ctx);
            } catch (RuntimeException e) {
                // stays QUARANTINED so the admin can try again
                if (ctx.lock() != null) {
                    ctx.lock().unlock();
                }
                throw e;
            }
        }, () -> ctx.lock().unlock());
    }

    @Override
    public String discard(String runUuid, AccessScope scope) {
        log.debug("discard: runUuid={}", runUuid);
        drop(quarantined(runUuid, scope, run -> { }), "Discarded by " + scope.principal());
        log.info("discard: runUuid={} discarded", runUuid);
        return runUuid;
    }

    private void drop(RunContext ctx, String message) {
        staging.deleteRun(ctx.runId());
        runJdbc.forgetIngestedFile(ctx.runId()); // the partner may send the corrected file again
        ctx.decide(RunStatus.DISCARDED, (String) null, message);
        runService.finish(ctx);
    }

    /** Only the person who uploaded the file (or an admin) decides about it. */
    private static void requireOwnUpload(SyncRunEntity run, AccessScope scope) {
        if (run.getSourceType() != SourceType.UPLOAD) {
            throw new BusinessException(403, "ADMIN_APPROVAL_REQUIRED", "This file came from an automatic feed; an admin approves or discards it");
        }
        if (scope.role() != Role.ADMIN && !scope.principal().equals(run.getTriggeredBy())) {
            throw new BusinessException(403, "NOT_YOUR_UPLOAD", "Only the user who uploaded this file, or an admin, can decide about it");
        }
    }

    private void requireConfirmable(SyncRunEntity run) {
        if (!ReasonCode.F_DEACT_CONFIRM.code().equals(run.getErrorCode())) {
            throw new BusinessException(403, "ADMIN_APPROVAL_REQUIRED", "This file would switch off more than "
                    + props.uploads().confirmMaxPct().stripTrailingZeros().toPlainString() + "% of the products; an admin has to approve it");
        }
        if (Instant.now().isAfter(run.getFinishedAt().plus(props.uploads().confirmExpiresAfter()))) {
            throw new BusinessException(409, "CONFIRMATION_EXPIRED", "The time to confirm is over; cancel this upload and send the file again");
        }
        // The list the uploader saw, and the prices in this file, may be older than what is live now.
        if (runs.existsByPartnerIdAndRunModeAndStatusInAndFinishedAtAfter(run.getPartnerId(), RunMode.LOAD,
                List.of(RunStatus.SUCCEEDED, RunStatus.COMPLETED_WITH_REJECTS), run.getFinishedAt())) {
            throw new BusinessException(409, "NEWER_FILE_LOADED", "Another file was loaded after this one; cancel this upload and send a current file");
        }
    }

    /**
     * Refuses the approval unless every valid row of the run is still staged. Promoting without them would load
     * nothing and, for a FULL feed, deactivate every product of the partner. The run stays QUARANTINED.
     */
    private void requireStagedRows(SyncRunEntity run) {
        int expected = run.getValidCount();
        if (expected == 0) {
            throw new BusinessException(409, "NO_VALID_ROWS",
                    "This run has no valid rows to load; discard it and send a corrected file");
        }
        int staged = staging.countValid(run.getId());
        if (staged != expected) {
            throw new BusinessException(409, "STAGED_ROWS_MISSING", "Only " + staged + " of " + expected
                    + " valid rows are still stored; discard this run and send the file again");
        }
    }

    /** Locks the partner, then checks the run; the lock is released again when a check refuses the decision. */
    private RunContext quarantined(String runUuid, AccessScope scope, Consumer<SyncRunEntity> checks) {
        PartnerConfig partner = partners.byId(find(runUuid, scope).getPartnerId());
        PartnerLock.RunLock lock = locks.tryLock(partner.code())
                .orElseThrow(() -> new RunInProgressException(partner.code(), runService.activeRunId(partner.id()).orElse(null)));
        try {
            SyncRunEntity run = find(runUuid, scope);   // read again: another decision may have finished before we got the lock
            checks.accept(run);
            return context(run, partner, lock, scope);
        } catch (RuntimeException e) {
            lock.unlock();
            throw e;
        }
    }

    private SyncRunEntity find(String runUuid, AccessScope scope) {
        SyncRunEntity run = runs.findByRunUuid(runUuid).filter(r -> scope.canSee(r.getPartnerId()))
                .orElseThrow(() -> new NotFoundException("Run " + runUuid + " not found"));
        if (run.getStatus() != RunStatus.QUARANTINED) {
            throw new BusinessException(409, "RUN_NOT_QUARANTINED", "Run is " + run.getStatus() + ", not QUARANTINED");
        }
        return run;
    }

    private static RunContext context(SyncRunEntity run, PartnerConfig partner, PartnerLock.RunLock lock, AccessScope scope) {
        RunContext ctx = new RunContext(run.getId(), run.getRunUuid(), partner, run.getRunMode(), run.getTriggerType(),
                run.getSourceType(), run.getParentRunId(), run.getRunUuid());
        ctx.lock(lock);
        ctx.approval(true);
        ctx.decidedBy(scope.principal());
        ctx.rawLocation(run.getRawLocation());
        ctx.counts().total = run.getTotalCount();
        ctx.counts().valid = run.getValidCount();
        ctx.counts().rejected = run.getRejectedCount();
        ctx.rejectRatio(run.getRejectRatio());
        return ctx;
    }
}
