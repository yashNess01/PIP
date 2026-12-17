package com.company.catalogsync.dto.response;

import com.company.catalogsync.model.RejectLine;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * Everything the uploader needs to see about a run in one answer: what happened, which rows to correct and
 * which products would be switched off. rejects holds the first rejected rows only; GET /runs/{runId}/rejects/export has all of them.
 */
public record UploadReport(String runId, String status, Result result, String message, String partnerCode, String fileName,
                           Map<String, Integer> counts, BigDecimal rejectRatio, BigDecimal rejectThresholdPct,
                           String errorCode, String errorMessage, List<RejectLine> rejects,
                           DeactivationPreview deactivations) {

    public enum Result {
        IN_PROGRESS, LOADED, LOADED_WITH_REJECTS, FILE_REJECTED, CONFIRMATION_REQUIRED, ADMIN_APPROVAL_REQUIRED,
        CANCELLED, DUPLICATE, VALIDATED, FAILED
    }
}
