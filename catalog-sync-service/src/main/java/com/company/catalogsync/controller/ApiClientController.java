package com.company.catalogsync.controller;

import com.company.catalogsync.dto.request.ApiClientCreate;
import com.company.catalogsync.dto.request.ApiClientCreateRequest;
import com.company.catalogsync.dto.response.ApiClientCreated;
import com.company.catalogsync.dto.response.ApiClientView;
import com.company.catalogsync.security.CurrentUser;
import com.company.catalogsync.service.ApiClientService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;

@RestController
@RequestMapping(ApiPaths.V1 + "/api-clients")
@Tag(name = "API clients", description = "Machine clients and their API keys (ADMIN)")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
@Slf4j
public class ApiClientController {

    private final ApiClientService clients;

    @GetMapping
    @Operation(summary = "List API clients (no keys)")
    public List<ApiClientView> list() {
        log.debug("list: fetching API clients");
        List<ApiClientView> result = clients.list();
        log.debug("list: returned {} clients", result.size());
        return result;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Create a client; the API key is shown once in this response")
    public ApiClientCreated create(@Valid @RequestBody ApiClientCreateRequest r) {
        log.debug("create: clientId={}, role={}, partnerCode={}", r.clientId(), r.role(), r.partnerCode());
        ApiClientCreated created = clients.create(
                new ApiClientCreate(r.clientId(), r.name(), r.role(), r.partnerCode(), r.expiresAt()),
                CurrentUser.scope());
        log.info("create: API client {} created with role {}", r.clientId(), r.role());
        return created;
    }

    @PostMapping("/{clientId}/rotate")
    @Operation(summary = "Issue a new key; the previous key keeps working until the next rotation")
    public ApiClientCreated rotate(@PathVariable String clientId) {
        log.debug("rotate: clientId={}", clientId);
        ApiClientCreated rotated = clients.rotate(clientId, CurrentUser.scope());
        log.info("rotate: API client {} key rotated", clientId);
        return rotated;
    }

    @DeleteMapping("/{clientId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Revoke a client")
    public void revoke(@PathVariable String clientId) {
        log.debug("revoke: clientId={}", clientId);
        clients.revoke(clientId, CurrentUser.scope());
        log.info("revoke: API client {} revoked", clientId);
    }
}
