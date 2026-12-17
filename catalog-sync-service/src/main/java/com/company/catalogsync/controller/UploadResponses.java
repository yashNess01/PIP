package com.company.catalogsync.controller;

import com.company.catalogsync.dto.response.UploadReport;
import com.company.catalogsync.exception.BusinessException;

import org.springframework.http.ResponseEntity;

import java.net.URI;
import java.util.Map;

/**
 * Turns a finished run into the direct answer of an upload: 200 with the report when the file was loaded or waits for
 * a decision, 422 when it was refused, 500 when it failed. Errors carry the same report in the problem's "report".
 */
final class UploadResponses {

    private UploadResponses() {
    }

    static ResponseEntity<Object> of(UploadReport r) {
        Map<String, Object> details = Map.of("runId", r.runId(), "report", r);
        return switch (r.result()) {
            case FILE_REJECTED -> {
                String why = r.errorMessage() == null ? r.message() : r.errorMessage();
                throw switch (r.errorCode() == null ? "" : r.errorCode()) {
                    case "F-RESUBMIT-PARENT" -> new BusinessException(422, "RESUBMIT_PARENT_INVALID", why, details);
                    case "F-THRESHOLD" -> new BusinessException(422, "TOO_MANY_REJECTS",
                            why + ". Nothing was loaded; correct the listed rows and upload the whole file again", details);
                    default -> new BusinessException(422, "FILE_REJECTED", why, details);
                };
            }
            case FAILED -> throw new BusinessException(500, "RUN_FAILED", r.message(), details);
            default -> ResponseEntity.ok().location(URI.create(ApiPaths.V1 + "/runs/" + r.runId())).body(r);
        };
    }
}
