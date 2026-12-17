package com.company.catalogsync.model;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * JSON body of every notification event (outbox row, SNS message, email input).
 * Counts and links only: never product rows.
 */
public record RunEventPayload(
        String eventType,
        String runId,
        String partnerCode,
        String partnerName,
        String status,
        String statusText,
        String runMode,
        String trigger,
        String fileName,
        String startedAt,
        Map<String, Integer> counts,
        BigDecimal rejectRatio,
        List<TopReason> topReasons,
        String errorCode,
        String errorMessage,
        Map<String, String> links) {

    public record TopReason(String code, long count, String partnerAction) {
    }
}
