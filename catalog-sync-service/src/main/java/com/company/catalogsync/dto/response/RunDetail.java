package com.company.catalogsync.dto.response;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;

public record RunDetail(String runId, String partnerCode, String status, String statusText, String runMode,
                        String trigger, String source, String triggeredBy, String fileName, Long fileSize,
                        String fileHash, Map<String, Integer> counts, BigDecimal rejectRatio,
                        List<ReasonCountView> topReasons, Map<String, Long> rejectResolution, String errorCode,
                        String errorMessage, int attempt, String parentRunId, String decidedBy, Instant decidedAt,
                        String instanceId, Instant startedAt, Instant heartbeatAt, Instant finishedAt) {
}
