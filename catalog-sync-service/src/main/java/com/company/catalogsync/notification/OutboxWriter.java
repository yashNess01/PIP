package com.company.catalogsync.notification;

import com.company.catalogsync.config.CatalogSyncProperties;
import com.company.catalogsync.entity.NotificationEntity;
import com.company.catalogsync.entity.ReasonCodeEntity;
import com.company.catalogsync.entity.SyncRunEntity;
import com.company.catalogsync.enums.EventType;
import com.company.catalogsync.enums.OutboxStatus;
import com.company.catalogsync.enums.RunMode;
import com.company.catalogsync.enums.RunStatus;
import com.company.catalogsync.enums.ReasonCode;
import com.company.catalogsync.enums.SourceType;
import com.company.catalogsync.model.PartnerConfig;
import com.company.catalogsync.model.RunEventPayload;
import com.company.catalogsync.repository.NotificationRepository;
import com.company.catalogsync.repository.ReasonCodeRepository;
import com.company.catalogsync.repository.jdbc.RejectJdbcRepository;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Writes notification events into the transactional outbox, in the same transaction that finalises
 * the run, so an alert is never lost and never sent for a rolled-back run.
 */
@Component
@RequiredArgsConstructor
public class OutboxWriter {

    private final NotificationRepository outbox;
    private final RejectJdbcRepository rejects;
    private final ReasonCodeRepository reasonCodes;
    private final JsonMapper json;
    private final CatalogSyncProperties props;

    /** Events for a run that has just reached a final or quarantined status. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void writeRunEvents(SyncRunEntity run, PartnerConfig partner) {
        if (run.getRunMode() == RunMode.VALIDATE_ONLY) {
            return; // dry runs report directly to the caller
        }
        List<EventType> events = new ArrayList<>();
        switch (run.getStatus()) {
            case FAILED -> events.add(EventType.RUN_FAILED);
            case QUARANTINED -> {
                if (!waitsForUploader(run)) {
                    events.add(EventType.RUN_QUARANTINED);
                }
            }
            case REJECTED_FILE -> {
                if (!returnedToUploader(run)) {
                    events.add(EventType.FILE_REJECTED);
                }
            }
            default -> {
            }
        }
        if (run.getStatus() != RunStatus.IN_PROGRESS) {
            events.add(EventType.RUN_SUMMARY);
        }
        for (EventType type : events) {
            NotificationEntity e = new NotificationEntity();
            e.setEventType(type);
            e.setRunId(run.getId());
            e.setPayload(json.writeValueAsString(payload(type, run, partner)));
            e.setStatus(OutboxStatus.PENDING);
            e.setAttempts(0);
            Instant now = Instant.now();
            e.setNextAttemptAt(now);
            e.setCreatedAt(now);
            outbox.save(e);
        }
    }

    RunEventPayload payload(EventType type, SyncRunEntity run, PartnerConfig partner) {
        Map<String, String> actions = new LinkedHashMap<>();
        for (ReasonCodeEntity rc : reasonCodes.findAll()) {
            actions.put(rc.getCode(), rc.getPartnerAction());
        }
        List<RunEventPayload.TopReason> top = rejects.topReasons(run.getId(), 5).stream()
                .map(r -> new RunEventPayload.TopReason(r.code(), r.count(), actions.get(r.code())))
                .toList();
        Map<String, Integer> counts = new LinkedHashMap<>();
        counts.put("total", run.getTotalCount());
        counts.put("valid", run.getValidCount());
        counts.put("rejected", run.getRejectedCount());
        counts.put("inserted", run.getInsertedCount());
        counts.put("updated", run.getUpdatedCount());
        counts.put("unchanged", run.getUnchangedCount());
        counts.put("deactivated", run.getDeactivatedCount());
        String base = props.publicBaseUrl() + "/api/v1";
        Map<String, String> links = new LinkedHashMap<>();
        links.put("run", base + "/runs/" + run.getRunUuid());
        links.put("rejects", base + "/runs/" + run.getRunUuid() + "/rejects/export");
        links.put("template", base + "/templates/catalog.csv");
        return new RunEventPayload(type.dbValue(), run.getRunUuid(), partner.code(), partner.name(),
                run.getStatus().dbValue(), statusText(run), run.getRunMode().dbValue(), run.getTriggerType().dbValue(),
                run.getFileName(), run.getStartedAt() == null ? null : run.getStartedAt().toString(), counts,
                run.getRejectRatio(), top, run.getErrorCode(), run.getErrorMessage(), links);
    }

    /** The uploader confirms or cancels: ops has nothing to do, the summary email is enough. */
    private static boolean waitsForUploader(SyncRunEntity run) {
        return ReasonCode.F_DEACT_CONFIRM.code().equals(run.getErrorCode());
    }

    /** Too many rejected rows in an upload: the uploader corrects them, the summary email lists them. */
    private static boolean returnedToUploader(SyncRunEntity run) {
        return run.getSourceType() == SourceType.UPLOAD && ReasonCode.F_THRESHOLD.code().equals(run.getErrorCode());
    }

    public static String statusText(SyncRunEntity run) {
        return switch (run.getStatus()) {
            case SUCCEEDED -> "Loaded successfully";
            case COMPLETED_WITH_REJECTS -> "Loaded with " + run.getRejectedCount() + " rejected rows";
            case QUARANTINED -> waitsForUploader(run)
                    ? "Waiting for your confirmation: this file would switch off live products. Nothing was loaded yet."
                    : "Held for review (" + run.getErrorCode() + "): nothing was loaded. An administrator will approve or discard it.";
            case REJECTED_FILE -> "File rejected (" + run.getErrorCode() + "): nothing was loaded. Fix the file and send it again.";
            case SKIPPED_DUPLICATE -> "Skipped: this file was already processed";
            case FAILED -> "Failed for a technical reason; operations has been alerted and the run will be retried.";
            case DISCARDED -> run.getDecidedBy() != null && run.getDecidedBy().equals(run.getTriggeredBy())
                    ? "Cancelled by the uploader: nothing was loaded."
                    : "Discarded by an administrator: nothing was loaded.";
            case VALIDATED -> "Dry run finished";
            case IN_PROGRESS -> "In progress";
        };
    }
}
