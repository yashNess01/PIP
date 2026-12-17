package com.company.catalogsync.controller;

import com.company.catalogsync.dto.response.ReasonCodeView;
import com.company.catalogsync.service.TemplateService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

@RestController
@Tag(name = "Reference", description = "Reason codes, file template and rules")
@RequiredArgsConstructor
@Slf4j
public class ReferenceController {

    private static final MediaType CSV = new MediaType("text", "csv", StandardCharsets.UTF_8);
    private final TemplateService templates;

    @GetMapping(ApiPaths.V1 + "/reason-codes")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Reason code catalogue with partner actions")
    public List<ReasonCodeView> reasonCodes() {
        log.debug("reasonCodes: fetching reason code catalogue");
        List<ReasonCodeView> result = templates.reasonCodes();
        log.debug("reasonCodes: returned {} reason codes", result.size());
        return result;
    }

    @GetMapping(path = ApiPaths.V1 + "/templates/catalog.csv", produces = "text/csv")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Canonical CSV template: header and two valid example rows")
    public ResponseEntity<String> template() {
        log.debug("template: building canonical CSV template");
        ResponseEntity<String> result = csv("catalog-template.csv", templates.canonicalCsv());
        log.debug("template: canonical CSV template built");
        return result;
    }

    @GetMapping(path = ApiPaths.V1 + "/templates/rules", produces = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Columns, file and record rules, and limits (JSON)")
    public Map<String, Object> rules() {
        log.debug("rules: building rules JSON");
        Map<String, Object> result = templates.rules();
        log.debug("rules: rules JSON built");
        return result;
    }

    private static ResponseEntity<String> csv(String name, String body) {
        return ResponseEntity.ok().contentType(CSV)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(name).build().toString())
                .body(body);
    }
}
