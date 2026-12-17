package com.company.catalogsync.dto.response;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;

public record RunSummary(String runId, String partnerCode, String status, String statusText, String runMode,
                         String trigger, String source, String fileName, Map<String, Integer> counts,
                         BigDecimal rejectRatio, Instant startedAt, Instant finishedAt) {
}
