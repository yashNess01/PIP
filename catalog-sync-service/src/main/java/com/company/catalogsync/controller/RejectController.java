package com.company.catalogsync.controller;

import com.company.catalogsync.dto.request.RejectSearch;
import com.company.catalogsync.dto.response.PageResult;
import com.company.catalogsync.dto.response.RejectView;
import com.company.catalogsync.security.CurrentUser;
import com.company.catalogsync.service.RejectQueryService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;

@RestController
@RequestMapping(ApiPaths.V1 + "/rejects")
@Tag(name = "Rejects", description = "Why was my product not updated?")
@RequiredArgsConstructor
@Slf4j
public class RejectController {

    private final RejectQueryService rejects;

    @GetMapping
    @PreAuthorize("hasAnyRole('VIEWER', 'PARTNER')")
    @Operation(summary = "Search rejects across runs by partner, GTIN, SKU, reason code and time")
    public PageResult<RejectView> search(
            @RequestParam(required = false) String partner, @RequestParam(required = false) String gtin,
            @RequestParam(required = false) String sku, @RequestParam(required = false) String reasonCode,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String sort) {
        log.debug("search: partner={}, gtin={}, sku={}, reasonCode={}, from={}, to={}, page={}, size={}",
                partner, gtin, sku, reasonCode, from, to, page, size);
        PageResult<RejectView> result = rejects.search(new RejectSearch(partner, gtin, sku, reasonCode, from, to), page, size, sort,
                CurrentUser.scope());
        log.debug("search: returned {} of {} rejects", result.content().size(), result.totalElements());
        return result;
    }
}
