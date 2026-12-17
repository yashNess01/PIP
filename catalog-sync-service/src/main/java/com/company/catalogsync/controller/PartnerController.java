package com.company.catalogsync.controller;

import com.company.catalogsync.dto.request.ContactCreate;
import com.company.catalogsync.dto.request.ContactRequest;
import com.company.catalogsync.dto.request.PartnerCreate;
import com.company.catalogsync.dto.request.PartnerCreateRequest;
import com.company.catalogsync.dto.request.PartnerUpdate;
import com.company.catalogsync.dto.request.PartnerUpdateRequest;
import com.company.catalogsync.dto.response.ContactView;
import com.company.catalogsync.dto.response.PartnerView;
import com.company.catalogsync.security.CurrentUser;
import com.company.catalogsync.service.PartnerAdminService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.net.URI;
import java.util.List;

@RestController
@RequestMapping(ApiPaths.V1 + "/partners")
@Tag(name = "Partners", description = "Partner configuration and supplier contacts")
@RequiredArgsConstructor
@Slf4j
public class PartnerController {

    private final PartnerAdminService partners;

    @GetMapping
    @PreAuthorize("hasRole('OPERATOR')")
    @Operation(summary = "List partners")
    public List<PartnerView> list() {
        log.debug("list: fetching partners");
        List<PartnerView> result = partners.list();
        log.debug("list: returned {} partners", result.size());
        return result;
    }

    @GetMapping("/{code}")
    @PreAuthorize("hasRole('OPERATOR')")
    @Operation(summary = "Read partner configuration")
    public PartnerView get(@PathVariable String code) {
        log.debug("get: code={}", code);
        PartnerView result = partners.get(code);
        log.debug("get: code={} found", code);
        return result;
    }

    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Onboard a partner (ADMIN)", description = """
            Creates a partner with its source, feed type, thresholds and optional supplier contacts. \
            201 with a Location header on success; 409 PARTNER_EXISTS when the code is taken; \
            400 INVALID_PARTNER when the API settings do not match the source type \
            (sourceType API needs apiBaseUrl, apiPagination, apiAuthType and, unless NONE, apiSecretRef; \
            other sources must not send api* fields). A FOLDER partner gets its inbound/{CODE} folder. \
            The partner's own API key is a separate step: POST /api/v1/api-clients with role PARTNER.""")
    public ResponseEntity<PartnerView> create(@Valid @RequestBody PartnerCreateRequest r) {
        log.debug("create: code={}, sourceType={}", r.code(), r.sourceType());
        List<ContactCreate> contactList = r.contacts() == null ? List.of() : r.contacts().stream()
                .map(c -> new ContactCreate(c.name(), c.email(), c.notifySummary(), c.notifyFailures())).toList();
        PartnerView created = partners.create(new PartnerCreate(r.code(), r.name(), r.feedType(), r.sourceType(),
                r.apiBaseUrl(), r.apiPagination(), r.apiPageSize(), r.apiAuthType(), r.apiSecretRef(),
                r.rejectThresholdPct(), r.deactivationGuardPct(), r.summaryMode(), r.enabled(), contactList),
                CurrentUser.scope());
        log.info("create: partner {} created", created.code());
        return ResponseEntity.created(URI.create(ApiPaths.V1 + "/partners/" + created.code())).body(created);
    }

    @PutMapping("/{code}")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Update partner configuration (thresholds, feed type, summary mode)")
    public PartnerView update(@PathVariable String code, @Valid @RequestBody PartnerUpdateRequest r) {
        log.debug("update: code={}, version={}", code, r.version());
        PartnerView result = partners.update(code, new PartnerUpdate(r.name(), r.feedType(), r.sourceType(),
                r.apiBaseUrl(), r.apiPagination(), r.apiPageSize(), r.apiAuthType(), r.apiSecretRef(), r.rejectThresholdPct(),
                r.deactivationGuardPct(), r.summaryMode(), r.enabled(), r.version()), CurrentUser.scope());
        log.info("update: partner {} configuration updated", code);
        return result;
    }

    @GetMapping("/{code}/contacts")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Supplier contacts (personal data: ADMIN only)")
    public List<ContactView> contacts(@PathVariable String code) {
        log.debug("contacts: code={}", code);
        List<ContactView> result = partners.contacts(code);
        log.debug("contacts: code={}, count={}", code, result.size());
        return result;
    }

    @PostMapping("/{code}/contacts")
    @PreAuthorize("hasRole('ADMIN')")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Add a supplier contact")
    public ContactView addContact(@PathVariable String code, @Valid @RequestBody ContactRequest r) {
        log.debug("addContact: code={}", code);
        ContactView result = partners.addContact(code, new ContactCreate(r.name(), r.email(), r.notifySummary(),
                r.notifyFailures()), CurrentUser.scope());
        log.info("addContact: contact added for partner {}", code);
        return result;
    }

    @DeleteMapping("/{code}/contacts/{contactId}")
    @PreAuthorize("hasRole('ADMIN')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Remove a supplier contact")
    public void deleteContact(@PathVariable String code, @PathVariable Long contactId) {
        log.debug("deleteContact: code={}, contactId={}", code, contactId);
        partners.deleteContact(code, contactId, CurrentUser.scope());
        log.info("deleteContact: contact {} removed from partner {}", contactId, code);
    }
}
