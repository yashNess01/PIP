package com.company.catalogsync.controller;

import com.company.catalogsync.config.CatalogSyncProperties;
import com.company.catalogsync.dto.request.UploadCommand;
import com.company.catalogsync.dto.response.IngestionAccepted;
import com.company.catalogsync.dto.response.DeactivationPreview;
import com.company.catalogsync.dto.response.RunDetail;
import com.company.catalogsync.dto.response.UploadReport;
import com.company.catalogsync.enums.RunStatus;
import com.company.catalogsync.enums.TriggerType;
import com.company.catalogsync.enums.UploadMode;
import com.company.catalogsync.exception.BusinessException;
import com.company.catalogsync.ingestion.RateLimiter;
import com.company.catalogsync.ingestion.UploadFileCheck;
import com.company.catalogsync.model.AccessScope;
import com.company.catalogsync.security.CurrentUser;
import com.company.catalogsync.service.IngestionService;
import com.company.catalogsync.service.RunQueryService;
import com.company.catalogsync.service.UploadReportService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.net.URI;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping(ApiPaths.V1 + "/ingestions")
@Tag(name = "Ingestion", description = "Upload a catalog file, dry-run it, or resubmit fixed rejects")
@RequiredArgsConstructor
@Slf4j
public class IngestionController {

    private final IngestionService ingestion;
    private final RunQueryService runs;
    private final UploadReportService reports;
    private final RateLimiter rateLimiter;
    private final CatalogSyncProperties props;

    @PostMapping(path = "/uploads", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAnyRole('OPERATOR', 'PARTNER')")
    @Operation(summary = "Upload a CSV",
            description = "Answers with the result: 200 loaded (with any rejected rows) or waiting for a decision, 422 file refused "
                    + "with the rows to correct. 202 with the run id when the file takes longer than uploads.sync-timeout, or always "
                    + "when uploads.sync-response=false or the header Prefer: respond-async is sent. 200 with the report for mode=validate. 400 when the file is not a .csv, is empty or is over 5 MB (nothing is stored). 409 DUPLICATE_FILE / RUN_IN_PROGRESS, 429 rate limited.")
    public ResponseEntity<Object> upload(
            @RequestPart("file") MultipartFile file,
            @RequestParam("partnerCode") String partnerCode,
            @Parameter(description = "validate = dry run, no load") @RequestParam(name = "mode", required = false) String mode,
            @Parameter(description = "Run id whose fixed rejects this file resubmits") @RequestParam(name = "resubmitOf", required = false) String resubmitOf,
            @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
            @Parameter(description = "respond-async = answer 202 at once, the result comes by email") @RequestHeader(name = "Prefer", required = false) String prefer,
            @Parameter(description = "SCHEDULED = started by a schedule outside the application (client-job/), saved as the trigger type of the run") @RequestHeader(name = "X-Trigger-Type", required = false) String triggerType) throws IOException {
        log.debug("upload: partnerCode={}, mode={}, resubmitOf={}, fileName={}",
                partnerCode, mode, resubmitOf, file.getOriginalFilename());
        AccessScope scope = CurrentUser.scope();
        UploadMode uploadMode;
        if ("validate".equalsIgnoreCase(mode)) {
            uploadMode = UploadMode.VALIDATE;
            rateLimiter.checkDryRun(partnerCode.toUpperCase());
        } else if (mode != null && !mode.isBlank()) {
            throw new BusinessException(400, "INVALID_MODE", "mode must be 'validate' or absent");
        } else {
            uploadMode = resubmitOf != null ? UploadMode.RESUBMIT : UploadMode.LOAD;
            rateLimiter.checkClient(scope.principal());
        }
        UploadFileCheck.check(file, props.limits().uploadMax().toBytes()); // 400 before anything is stored
        IngestionAccepted accepted;
        try (InputStream in = file.getInputStream()) {
            accepted = ingestion.upload(new UploadCommand(partnerCode, file.getOriginalFilename(), in,
                    uploadMode, resubmitOf, idempotencyKey, scope, prefer != null && prefer.toLowerCase().contains("respond-async"),
                    TriggerType.SCHEDULED.dbValue().equalsIgnoreCase(triggerType)));
        }
        if (uploadMode == UploadMode.VALIDATE) {
            log.debug("upload: dry run complete, runId={}", accepted.runId());
            return ResponseEntity.ok(dryRunReport(accepted, scope));
        }
        if (accepted.status() != RunStatus.IN_PROGRESS) {
            UploadReport report = reports.report(accepted.runId(), scope);
            log.info("upload: partnerCode={}, runId={}, result={}", partnerCode, accepted.runId(), report.result());
            return UploadResponses.of(report);
        }
        Map<String, Object> body = accepted(accepted);
        URI location = URI.create(ApiPaths.V1 + "/runs/" + accepted.runId());
        log.debug("upload: runId={}, status={}, existing={}", accepted.runId(), accepted.status(), accepted.existing());
        return accepted.existing() ? ResponseEntity.ok().location(location).body(body)
                : ResponseEntity.accepted().location(location).body(body);
    }

    static Map<String, Object> accepted(IngestionAccepted a) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("runId", a.runId());
        body.put("status", a.status().dbValue());
        body.put("partnerCode", a.partner().code());
        body.put("fileName", a.fileName());
        return body;
    }

    private Map<String, Object> dryRunReport(IngestionAccepted a, AccessScope scope) {
        RunDetail run = runs.get(a.runId(), scope);
        UploadReport report = reports.report(a.runId(), scope);
        DeactivationPreview deactivations = report.deactivations();
        BigDecimal threshold = report.rejectThresholdPct();
        boolean tooManyRejects = "VALIDATED".equals(run.status()) && run.rejectRatio() != null
                && run.rejectRatio().compareTo(threshold) > 0;
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("runId", run.runId());
        body.put("status", run.status());
        body.put("partnerCode", run.partnerCode());
        body.put("fileName", run.fileName());
        body.put("summary", DryRunSummary.of(report, tooManyRejects, a.warning() != null));
        Map<String, Integer> counts = new LinkedHashMap<>(run.counts());
        counts.keySet().retainAll(List.of("total", "valid", "rejected"));   // nothing is loaded, so the others are always 0
        body.put("counts", counts);
        body.put("rejectRatio", run.rejectRatio());
        body.put("rejectThresholdPct", threshold);
        body.put("wouldBeRejected", tooManyRejects);
        body.put("wouldBeQuarantined", !tooManyRejects && deactivations != null && deactivations.decidedBy() != null);
        body.put("errorCode", run.errorCode());
        body.put("errorMessage", run.errorMessage());
        body.put("topReasons", run.topReasons());
        body.put("rejects", report.rejects());
        body.put("deactivations", deactivations);
        body.put("warnings", a.warning() == null ? List.of() : List.of(a.warning()));
        return body;
    }
}
