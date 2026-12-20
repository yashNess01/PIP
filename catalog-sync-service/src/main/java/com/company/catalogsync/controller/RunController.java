package com.company.catalogsync.controller;

import com.company.catalogsync.dto.request.RunFilter;
import com.company.catalogsync.dto.request.TriggerRequest;
import com.company.catalogsync.dto.response.DeactivationView;
import com.company.catalogsync.dto.response.IngestionAccepted;
import com.company.catalogsync.dto.response.PageResult;
import com.company.catalogsync.dto.response.RejectView;
import com.company.catalogsync.dto.response.RunDetail;
import com.company.catalogsync.dto.response.RunSummary;
import com.company.catalogsync.dto.response.TriggerResult;
import com.company.catalogsync.dto.response.UploadReport;
import com.company.catalogsync.enums.Resolution;
import com.company.catalogsync.enums.RunStatus;
import com.company.catalogsync.enums.TriggerType;
import com.company.catalogsync.ingestion.RateLimiter;
import com.company.catalogsync.model.AccessScope;
import com.company.catalogsync.security.CurrentUser;
import com.company.catalogsync.service.IngestionService;
import com.company.catalogsync.service.QuarantineService;
import com.company.catalogsync.service.RejectQueryService;
import com.company.catalogsync.service.RunQueryService;
import com.company.catalogsync.service.UploadReportService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;

@RestController
@RequestMapping(ApiPaths.V1 + "/runs")
@Tag(name = "Runs", description = "Run history, manual trigger, retry, quarantine decisions and rejects")
@RequiredArgsConstructor
@Slf4j
public class RunController {

    private final RunQueryService runs;
    private final RejectQueryService rejects;
    private final IngestionService ingestion;
    private final QuarantineService quarantine;
    private final UploadReportService reports;
    private final RateLimiter rateLimiter;

    @PostMapping
    @PreAuthorize("hasRole('OPERATOR')")
    @Operation(summary = "Manual trigger", description = "Runs the partner's configured source (API, S3 or folder) now. 202 with the files being processed, "
            + "200 when there are no new files, 409 RUN_IN_PROGRESS, 422 NO_PULL_SOURCE / FOLDER_NOT_FOUND.")
    public ResponseEntity<TriggerResult> trigger(@Valid @RequestBody TriggerRequest request,
            @Parameter(description = "SCHEDULED = started by a schedule outside the application (client-job/), saved as the trigger type of the run") @RequestHeader(name = "X-Trigger-Type", required = false) String triggerType) {
        log.debug("trigger: partnerCode={}", request.partnerCode());
        AccessScope scope = CurrentUser.scope();
        rateLimiter.checkClient(scope.principal());
        TriggerType trigger = TriggerType.SCHEDULED.dbValue().equalsIgnoreCase(triggerType) ? TriggerType.SCHEDULED : TriggerType.MANUAL;
        TriggerResult result = ingestion.trigger(request.partnerCode(), trigger, scope);
        log.info("trigger: partnerCode={}, status={}, runId={}", request.partnerCode(), result.status(), result.runId());
        if (!result.started()) {
            return ResponseEntity.ok(result);
        }
        return result.runId() == null ? ResponseEntity.accepted().body(result)
                : ResponseEntity.accepted().location(URI.create(ApiPaths.V1 + "/runs/" + result.runId())).body(result);
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('VIEWER', 'PARTNER')")
    @Operation(summary = "Run history")
    public PageResult<RunSummary> list(
            @RequestParam(required = false) String partnerCode,
            @RequestParam(required = false) RunStatus status,
            @RequestParam(required = false) TriggerType trigger,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String sort) {
        log.debug("list: partnerCode={}, status={}, trigger={}, from={}, to={}, page={}, size={}",
                partnerCode, status, trigger, from, to, page, size);
        PageResult<RunSummary> result = runs.list(new RunFilter(partnerCode, status, trigger, from, to), page, size, sort, CurrentUser.scope());
        log.debug("list: returned {} of {} runs", result.content().size(), result.totalElements());
        return result;
    }

    @GetMapping("/{runId}")
    @PreAuthorize("hasAnyRole('VIEWER', 'PARTNER')")
    @Operation(summary = "Run detail: status, counts, timings, file, errors, top reasons")
    public RunDetail get(@PathVariable String runId) {
        log.debug("get: runId={}", runId);
        RunDetail result = runs.get(runId, CurrentUser.scope());
        log.debug("get: runId={}, status={}", runId, result.status());
        return result;
    }

    @GetMapping("/{runId}/report")
    @PreAuthorize("hasAnyRole('VIEWER', 'PARTNER')")
    @Operation(summary = "Upload report: result, rows to correct, products that would be switched off",
            description = "The same answer a direct upload gives; use it after a 202")
    public UploadReport report(@PathVariable String runId) {
        log.debug("report: runId={}", runId);
        return reports.report(runId, CurrentUser.scope());
    }

    @GetMapping("/{runId}/deactivations")
    @PreAuthorize("hasAnyRole('VIEWER', 'PARTNER')")
    @Operation(summary = "All live products that a waiting FULL file would switch off")
    public PageResult<DeactivationView> deactivations(@PathVariable String runId, @RequestParam(required = false) Integer page,
                                                      @RequestParam(required = false) Integer size) {
        log.debug("deactivations: runId={}, page={}, size={}", runId, page, size);
        return reports.deactivations(runId, page, size, CurrentUser.scope());
    }

    @PostMapping("/{runId}/confirm")
    @PreAuthorize("hasAnyRole('OPERATOR', 'PARTNER')")
    @Operation(summary = "Confirm your own upload that would switch products off",
            description = "Loads the file. 403 when an admin has to approve it or somebody else uploaded it; "
                    + "409 CONFIRMATION_EXPIRED / NEWER_FILE_LOADED")
    public ResponseEntity<Object> confirm(@PathVariable String runId) {
        log.debug("confirm: runId={}", runId);
        AccessScope scope = CurrentUser.scope();
        rateLimiter.checkClient(scope.principal());
        UploadReport report = reports.report(quarantine.confirm(runId, scope), scope);
        if (report.result() == UploadReport.Result.CONFIRMATION_REQUIRED) {   // confirmed, still loading in the background
            return ResponseEntity.accepted().location(URI.create(ApiPaths.V1 + "/runs/" + runId))
                    .body(Map.of("runId", runId, "decision", "CONFIRMED"));
        }
        return UploadResponses.of(report);
    }

    @PostMapping("/{runId}/cancel")
    @PreAuthorize("hasAnyRole('OPERATOR', 'PARTNER')")
    @Operation(summary = "Cancel your own waiting upload: nothing is loaded, the file can be sent again")
    public UploadReport cancel(@PathVariable String runId) {
        log.debug("cancel: runId={}", runId);
        AccessScope scope = CurrentUser.scope();
        return reports.report(quarantine.cancel(runId, scope), scope);
    }

    @GetMapping("/{runId}/rejects")
    @PreAuthorize("hasAnyRole('VIEWER', 'PARTNER')")
    @Operation(summary = "Rejected records of a run")
    public PageResult<RejectView> rejects(@PathVariable String runId,
                                                             @RequestParam(required = false) String reasonCode,
                                                             @RequestParam(required = false) Resolution resolution,
                                                             @RequestParam(required = false) Integer page,
                                                             @RequestParam(required = false) Integer size,
                                                             @RequestParam(required = false) String sort) {
        log.debug("rejects: runId={}, reasonCode={}, resolution={}, page={}, size={}", runId, reasonCode, resolution, page, size);
        PageResult<RejectView> result = rejects.forRun(runId, reasonCode, resolution, page, size, sort, CurrentUser.scope());
        log.debug("rejects: runId={}, returned {} of {} rejects", runId, result.content().size(), result.totalElements());
        return result;
    }

    @GetMapping(path = "/{runId}/rejects/export", produces = "text/csv")
    @PreAuthorize("hasAnyRole('VIEWER', 'PARTNER')")
    @Operation(summary = "Rejects as CSV", description = "One line per rejected row: row_number, reject_ref, every template column as sent, error_description, how_to_fix "
            + "(the file the run summary email attaches). Correct it and upload it as it is with ?resubmitOf. Open rejects only unless includeResolved=true")
    public ResponseEntity<StreamingResponseBody> export(@PathVariable String runId,
                                                        @RequestParam(defaultValue = "false") boolean includeResolved) {
        log.debug("export: runId={}, includeResolved={}", runId, includeResolved);
        AccessScope scope = CurrentUser.scope();
        runs.find(runId, scope); // 404 before streaming starts
        StreamingResponseBody body = out -> rejects.exportCsv(runId, includeResolved, scope, out);
        log.debug("export: runId={}, streaming started", runId);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename("rejects_" + runId + ".csv", StandardCharsets.UTF_8).build().toString())
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .body(body);
    }

    @GetMapping(path = "/{runId}/file")
    @PreAuthorize("hasAnyRole('OPERATOR', 'PARTNER')")
    @Operation(summary = "Download the archived original file")
    public ResponseEntity<StreamingResponseBody> file(@PathVariable String runId) {
        log.debug("file: runId={}", runId);
        AccessScope scope = CurrentUser.scope();
        String name = rejects.fileName(runId, scope);
        StreamingResponseBody body = out -> rejects.downloadFile(runId, scope, out);
        log.debug("file: runId={}, fileName={}", runId, name);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(name, StandardCharsets.UTF_8).build().toString())
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .body(body);
    }

    @PostMapping("/{runId}/retry")
    @PreAuthorize("hasRole('OPERATOR')")
    @Operation(summary = "Re-run a FAILED run from its archived input")
    public ResponseEntity<Map<String, Object>> retry(@PathVariable String runId) {
        log.debug("retry: runId={}", runId);
        IngestionAccepted a = ingestion.retry(runId, CurrentUser.scope());
        log.info("retry: runId={}, newRunId={}", runId, a.runId());
        return ResponseEntity.accepted().location(URI.create(ApiPaths.V1 + "/runs/" + a.runId())).body(IngestionController.accepted(a));
    }

    @PostMapping("/{runId}/approve")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Approve a QUARANTINED run: promote its valid rows")
    public ResponseEntity<Map<String, Object>> approve(@PathVariable String runId) {
        log.debug("approve: runId={}", runId);
        String id = quarantine.approve(runId, CurrentUser.scope());
        log.info("approve: runId={} approved", id);
        return ResponseEntity.accepted().location(URI.create(ApiPaths.V1 + "/runs/" + id)).body(Map.of("runId", id, "decision", "APPROVED"));
    }

    @PostMapping("/{runId}/discard")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Discard a QUARANTINED run")
    public Map<String, Object> discard(@PathVariable String runId) {
        log.debug("discard: runId={}", runId);
        String id = quarantine.discard(runId, CurrentUser.scope());
        log.info("discard: runId={} discarded", id);
        return Map.of("runId", id, "status", RunStatus.DISCARDED.dbValue());
    }
}
