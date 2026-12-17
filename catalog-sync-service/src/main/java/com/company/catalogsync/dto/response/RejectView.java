package com.company.catalogsync.dto.response;

import java.time.Instant;
import java.util.List;
import java.util.Map;

public record RejectView(String rejectRef, String runId, String partnerCode, int rowNumber, String gtin,
                         String partnerSku, String primaryReasonCode, List<Map<String, String>> reasons,
                         String rawRecord, String resolution, String resolvedByRunId, Instant resolvedAt,
                         Instant createdAt) {
}
