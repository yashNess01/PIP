package com.company.catalogsync.service.impl;

import com.company.catalogsync.config.CatalogSyncProperties;
import com.company.catalogsync.entity.SyncRunEntity;
import com.company.catalogsync.enums.ReasonCode;
import com.company.catalogsync.enums.RunStatus;
import com.company.catalogsync.enums.TriggerType;
import com.company.catalogsync.exception.RunInProgressException;
import com.company.catalogsync.lock.PartnerLock;
import com.company.catalogsync.model.PartnerConfig;
import com.company.catalogsync.model.RunContext;
import com.company.catalogsync.repository.SyncRunRepository;
import com.company.catalogsync.repository.jdbc.RunJdbcRepository;
import com.company.catalogsync.service.HousekeepingService;
import com.company.catalogsync.service.IngestionService;
import com.company.catalogsync.service.PartnerConfigService;
import com.company.catalogsync.service.RunService;
import com.company.catalogsync.storage.ObjectStorage;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;

/** Crash recovery, automatic retry and retention clean-up (design section 13.2). */
@Service
@Slf4j
public class HousekeepingServiceImpl implements HousekeepingService {

    public static final String ABANDONED = "ABANDONED";
    private static final int BATCH = 5000;

    private final SyncRunRepository runs;
    private final RunService runService;
    private final PartnerLock locks;
    private final PartnerConfigService partners;
    private final IngestionService ingestion;
    private final RunJdbcRepository jdbc;
    private final ObjectStorage storage;
    private final CatalogSyncProperties.Retention retention;

    public HousekeepingServiceImpl(SyncRunRepository runs, RunService runService, PartnerLock locks, PartnerConfigService partners,
                               IngestionService ingestion, RunJdbcRepository jdbc, ObjectStorage storage,
                               CatalogSyncProperties props) {
        this.runs = runs;
        this.runService = runService;
        this.locks = locks;
        this.partners = partners;
        this.ingestion = ingestion;
        this.jdbc = jdbc;
        this.storage = storage;
        this.retention = props.retention();
    }

    /** IN_PROGRESS runs whose heartbeat is older than 10 minutes belonged to a crashed instance: FAILED (ABANDONED). */
    @Override
    public int recoverStaleRuns() {
        log.debug("recoverStaleRuns: scanning for stale IN_PROGRESS runs");
        Instant cutoff = Instant.now().minus(retention.staleRunAfter());
        int n = 0;
        for (SyncRunEntity run : runs.findByStatusAndHeartbeatAtBefore(RunStatus.IN_PROGRESS, cutoff)) {
            PartnerConfig partner = partners.byId(run.getPartnerId());
            RunContext ctx = new RunContext(run.getId(), run.getRunUuid(), partner, run.getRunMode(), run.getTriggerType(),
                    run.getSourceType(), run.getParentRunId(), run.getRunUuid());
            runService.fail(ctx, ABANDONED, "No heartbeat since " + run.getHeartbeatAt() + " from instance " + run.getInstanceId());
            locks.forceRelease(partner.code(), run.getInstanceId());
            log.warn("Run {} of partner {} marked ABANDONED", run.getRunUuid(), partner.code());
            n++;
        }
        log.debug("recoverStaleRuns: {} run(s) recovered", n);
        return n;
    }

    /** One automatic run-level retry, 30 minutes after a source-unavailable failure. */
    @Override
    public int autoRetrySourceFailures() {
        log.debug("autoRetrySourceFailures: scanning for source-unavailable failures to retry");
        Instant now = Instant.now();
        int n = 0;
        for (SyncRunEntity failed : runs.findAutoRetryCandidates(RunStatus.FAILED, ReasonCode.F_SOURCE_UNAVAILABLE.code(),
                now.minus(Duration.ofMinutes(30)), now.minus(Duration.ofHours(24)))) {
            try {
                ingestion.retry(failed, TriggerType.RETRY, "auto-retry");
                n++;
            } catch (RunInProgressException e) {
                log.info("Auto-retry of {} postponed: partner busy", failed.getRunUuid());
            } catch (RuntimeException e) {
                log.warn("Auto-retry of {} failed: {}", failed.getRunUuid(), e.getMessage());
            }
        }
        log.debug("autoRetrySourceFailures: {} run(s) retried", n);
        return n;
    }

    @Override
    public int purgeRejects() {
        log.debug("purgeRejects: purging rejected_record rows older than {}", retention.rejects());
        int n = jdbc.deleteInBatches("DELETE FROM rejected_record WHERE created_at < ?", BATCH, ts(retention.rejects()));
        log.debug("purgeRejects: {} row(s) purged", n);
        return n;
    }

    /**
     * Staging rows of finished runs older than 7 days, and rejects of dry runs older than 7 days. QUARANTINED runs
     * are not finished: their rows stay until an admin approves or discards, because approve loads exactly those rows.
     */
    @Override
    public int purgeStaging() {
        log.debug("purgeStaging: purging staging rows older than {}", retention.staging());
        Timestamp cutoff = ts(retention.staging());
        int n = jdbc.deleteInBatches("""
                DELETE FROM staging_record WHERE run_id IN
                  (SELECT id FROM (SELECT id FROM sync_run WHERE started_at < ?
                                   AND status NOT IN ('IN_PROGRESS', 'QUARANTINED')) old)""", BATCH, cutoff);
        n += jdbc.deleteInBatches("""
                DELETE FROM rejected_record WHERE run_id IN
                  (SELECT id FROM (SELECT id FROM sync_run WHERE run_mode = 'VALIDATE_ONLY' AND started_at < ?) old)""", BATCH, cutoff);
        log.debug("purgeStaging: {} row(s) purged", n);
        return n;
    }

    @Override
    public int purgeInactiveProducts() {
        log.debug("purgeInactiveProducts: purging inactive/discontinued products older than {}", retention.inactive());
        int n = jdbc.deleteInBatches("""
                DELETE FROM product WHERE status IN ('INACTIVE', 'DISCONTINUED') AND deactivated_at < ?""",
                BATCH, ts(retention.inactive()));
        log.debug("purgeInactiveProducts: {} row(s) purged", n);
        return n;
    }

    @Override
    public int purgeRuns() {
        log.debug("purgeRuns: purging sync_run rows older than {}", retention.runs());
        int n = jdbc.deleteInBatches("""
                DELETE FROM sync_run WHERE started_at < ? AND status <> 'IN_PROGRESS'
                  AND NOT EXISTS (SELECT 1 FROM rejected_record r WHERE r.run_id = sync_run.id)""", BATCH, ts(retention.runs()));
        log.debug("purgeRuns: {} row(s) purged", n);
        return n;
    }

    @Override
    public int purgeSentOutbox() {
        log.debug("purgeSentOutbox: purging sent notifications older than 30 days");
        int n = jdbc.deleteInBatches("DELETE FROM notification WHERE status = 'SENT' AND sent_at < ?",
                BATCH, ts(Duration.ofDays(30)));
        log.debug("purgeSentOutbox: {} row(s) purged", n);
        return n;
    }

    /** Raw archive retention where no S3 lifecycle rule exists (filesystem fallback). */
    @Override
    public int purgeRawFiles() {
        log.debug("purgeRawFiles: purging raw files older than {}", retention.raw());
        try {
            int n = storage.deleteOlderThan("raw", Instant.now().minus(retention.raw()));
            log.debug("purgeRawFiles: {} file(s) purged", n);
            return n;
        } catch (IOException e) {
            log.warn("Raw file purge failed: {}", e.getMessage());
            return 0;
        }
    }

    private static Timestamp ts(Duration age) {
        return Timestamp.from(Instant.now().minus(age));
    }
}
