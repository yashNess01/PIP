package com.company.catalogsync.scheduler;

import com.company.catalogsync.config.CatalogSyncProperties;
import com.company.catalogsync.enums.SourceType;
import com.company.catalogsync.enums.TriggerType;
import com.company.catalogsync.ingestion.ScheduledSources;
import com.company.catalogsync.notification.OutboxRelay;
import com.company.catalogsync.notification.SqsAlertConsumer;
import com.company.catalogsync.service.ApiClientService;
import com.company.catalogsync.service.HousekeepingService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Every scheduled job (design table 16), all ShedLock-protected so each runs on one instance only.
 * Times are IST. Disable all with catalog-sync.scheduling.enabled=false (tests).
 */
@Component
@ConditionalOnProperty(name = "catalog-sync.scheduling.enabled", havingValue = "true", matchIfMissing = true)
@Slf4j
@RequiredArgsConstructor
public class ScheduledJobs {

    private static final String IST = "Asia/Kolkata";

    private final ScheduledSources sources;
    private final OutboxRelay outboxRelay;
    private final HousekeepingService housekeeping;
    private final ApiClientService apiClients;
    private final ObjectProvider<SqsAlertConsumer> sqsConsumer;
    private final CatalogSyncProperties props;

    /**
     * Partner API, S3 and shared folder partners (folder only when its mode is SCHEDULED). Off when nightly-cron is "-";
     * the script in client-job/ then starts the loads from outside.
     */
    @Scheduled(cron = "${catalog-sync.schedule.nightly-cron:0 0 2 * * *}", zone = IST)
    @SchedulerLock(name = "nightly-sync", lockAtMostFor = "PT3H", lockAtLeastFor = "PT1M")
    public void nightlySync() {
        List<SourceType> types = props.folder().mode() == CatalogSyncProperties.FolderMode.POLLING
                ? List.of(SourceType.API, SourceType.S3)
                : List.of(SourceType.API, SourceType.S3, SourceType.FOLDER);
        sources.runAll(TriggerType.SCHEDULED, types);
    }

    /** Optional folder polling (catalog-sync.folder.mode=POLLING). */
    @Scheduled(fixedDelayString = "${catalog-sync.folder.poll-interval:30s}", initialDelayString = "30s")
    @SchedulerLock(name = "folder-poll", lockAtMostFor = "PT30M")
    public void folderPoll() {
        if (props.folder().mode() == CatalogSyncProperties.FolderMode.POLLING) {
            sources.runAll(TriggerType.FOLDER, List.of(SourceType.FOLDER));
        }
    }

    @Scheduled(fixedDelayString = "${catalog-sync.jobs.outbox-relay-every:10s}", initialDelayString = "10s")
    @SchedulerLock(name = "outbox-relay", lockAtMostFor = "PT5M")
    public void outboxRelay() {
        outboxRelay.publishPending();
    }

    /** SNS -> SQS -> email notifier. Runs on every instance; SQS hands each message to one consumer. */
    @Scheduled(fixedDelayString = "1s", initialDelayString = "15s")
    public void alertQueue() {
        SqsAlertConsumer consumer = sqsConsumer.getIfAvailable();
        if (consumer != null) {
            try {
                consumer.poll();
            } catch (RuntimeException e) {
                log.warn("Alert queue poll failed: {}", e.getMessage());
            }
        }
    }

    // Keep this well under catalog-sync.retention.stale-run-after (10m), or crashed runs hold the partner lock longer.
    @Scheduled(fixedDelayString = "${catalog-sync.jobs.stale-run-check-every:5m}", initialDelayString = "1m")
    @SchedulerLock(name = "stale-run-recovery", lockAtMostFor = "PT10M")
    public void staleRunRecovery() {
        housekeeping.recoverStaleRuns();
        housekeeping.autoRetrySourceFailures();
    }

    @Scheduled(cron = "${catalog-sync.jobs.reject-cleanup-cron:0 30 3 * * *}", zone = IST)
    @SchedulerLock(name = "reject-cleanup", lockAtMostFor = "PT1H")
    public void rejectCleanup() {
        log.info("Reject cleanup removed {} rows", housekeeping.purgeRejects());
    }

    @Scheduled(cron = "${catalog-sync.jobs.staging-cleanup-cron:0 45 3 * * *}", zone = IST)
    @SchedulerLock(name = "staging-cleanup", lockAtMostFor = "PT1H")
    public void stagingCleanup() {
        log.info("Staging cleanup removed {} rows", housekeeping.purgeStaging());
        housekeeping.purgeSentOutbox();
        housekeeping.purgeRawFiles();
    }

    @Scheduled(cron = "${catalog-sync.jobs.inactive-product-purge-cron:0 0 4 * * SUN}", zone = IST)
    @SchedulerLock(name = "inactive-product-purge", lockAtMostFor = "PT2H")
    public void inactiveProductPurge() {
        log.info("Inactive product purge removed {} products", housekeeping.purgeInactiveProducts());
    }

    @Scheduled(cron = "${catalog-sync.jobs.run-history-purge-cron:0 30 4 1 * *}", zone = IST)
    @SchedulerLock(name = "run-history-purge", lockAtMostFor = "PT2H")
    public void runHistoryPurge() {
        log.info("Run history purge removed {} runs", housekeeping.purgeRuns());
    }

    /** Removes rotated-out API keys whose grace period has ended (auth refuses them already; this tidies the table). */
    @Scheduled(cron = "${catalog-sync.jobs.rotated-key-cleanup-cron:0 15 * * * *}", zone = IST)
    @SchedulerLock(name = "rotated-key-cleanup", lockAtMostFor = "PT10M")
    public void rotatedKeyCleanup() {
        int cleared = apiClients.clearExpiredPreviousKeys();
        if (cleared > 0) {
            log.info("Rotated key cleanup removed {} expired previous keys", cleared);
        }
    }
}
