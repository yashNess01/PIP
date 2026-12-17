package com.company.catalogsync.service.impl;

import com.company.catalogsync.config.CatalogSyncProperties;
import com.company.catalogsync.dto.request.ContactCreate;
import com.company.catalogsync.dto.request.PartnerCreate;
import com.company.catalogsync.dto.request.PartnerUpdate;
import com.company.catalogsync.dto.response.ContactView;
import com.company.catalogsync.dto.response.PartnerView;
import com.company.catalogsync.entity.PartnerContactEntity;
import com.company.catalogsync.entity.PartnerEntity;
import com.company.catalogsync.enums.ApiAuthType;
import com.company.catalogsync.enums.SourceType;
import com.company.catalogsync.enums.SummaryMode;
import com.company.catalogsync.exception.BusinessException;
import com.company.catalogsync.exception.NotFoundException;
import com.company.catalogsync.model.AccessScope;
import com.company.catalogsync.repository.PartnerContactRepository;
import com.company.catalogsync.repository.PartnerRepository;
import com.company.catalogsync.service.PartnerAdminService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Partner configuration and supplier contacts (ADMIN changes are logged with the user id). */
@Service
@Transactional
@RequiredArgsConstructor
@Slf4j
public class PartnerAdminServiceImpl implements PartnerAdminService {

    private static final Logger audit = LoggerFactory.getLogger("AUDIT");
    private static final int DEFAULT_API_PAGE_SIZE = 500;

    private final PartnerRepository partners;
    private final PartnerContactRepository contacts;
    private final CatalogSyncProperties props;

    @Transactional(readOnly = true)
    @Override
    public List<PartnerView> list() {
        log.debug("list: fetching partners");
        List<PartnerView> result = partners.findAll().stream().map(PartnerAdminServiceImpl::view).toList();
        log.debug("list: returned {} partners", result.size());
        return result;
    }

    @Transactional(readOnly = true)
    @Override
    public PartnerView get(String code) {
        log.debug("get: code={}", code);
        PartnerView result = view(find(code));
        log.debug("get: code={} found", code);
        return result;
    }

    /**
     * Onboards a partner. Thresholds default to catalog-sync.defaults; feedType and sourceType are required.
     * API settings are checked against the source type so a partner can never be half configured.
     */
    @Override
    public PartnerView create(PartnerCreate c, AccessScope by) {
        String code = c.code().trim().toUpperCase(Locale.ROOT);
        log.debug("create: code={}, sourceType={}, feedType={}", code, c.sourceType(), c.feedType());
        if (partners.existsByCode(code)) {
            throw new BusinessException(409, "PARTNER_EXISTS", "Partner " + code + " already exists");
        }
        List<String> problems = apiSettingProblems(c);
        List<ContactCreate> contactList = c.contacts() == null ? List.of() : c.contacts();
        Set<String> emails = new HashSet<>();
        for (ContactCreate contact : contactList) {
            if (!emails.add(contact.email().trim().toLowerCase(Locale.ROOT))) {
                problems.add("contact email " + contact.email() + " is listed twice");
            }
        }
        if (!problems.isEmpty()) {
            log.debug("create: code={} refused: {}", code, problems);
            throw new BusinessException(400, "INVALID_PARTNER", "Partner " + code + " is not valid: " + String.join("; ", problems));
        }

        PartnerEntity p = new PartnerEntity();
        p.setCode(code);
        p.setName(c.name().trim());
        p.setFeedType(c.feedType());
        p.setSourceType(c.sourceType());
        boolean api = c.sourceType() == SourceType.API;
        p.setApiBaseUrl(api ? c.apiBaseUrl().trim() : null);
        p.setApiPagination(api ? c.apiPagination() : null);
        p.setApiPageSize(api && c.apiPageSize() != null ? c.apiPageSize() : DEFAULT_API_PAGE_SIZE);
        p.setApiAuthType(api ? c.apiAuthType() : ApiAuthType.NONE);
        p.setApiSecretRef(api && c.apiAuthType() != ApiAuthType.NONE ? c.apiSecretRef().trim() : null);
        p.setRejectThresholdPct(c.rejectThresholdPct() != null ? c.rejectThresholdPct() : props.defaults().rejectThresholdPct());
        p.setDeactivationGuardPct(c.deactivationGuardPct() != null ? c.deactivationGuardPct() : props.defaults().deactivationGuardPct());
        p.setSummaryMode(c.summaryMode() != null ? c.summaryMode() : SummaryMode.EVERY_RUN);
        p.setEnabled(c.enabled() == null || c.enabled());
        p.setUpdatedBy(by.principal());
        partners.saveAndFlush(p);

        List<Long> contactIds = new ArrayList<>();
        for (ContactCreate contact : contactList) {
            PartnerContactEntity e = new PartnerContactEntity();
            e.setPartnerId(p.getId());
            e.setName(contact.name().trim());
            e.setEmail(contact.email().trim());
            e.setNotifySummary(contact.notifySummary() == null || contact.notifySummary());
            e.setNotifyFailures(contact.notifyFailures() == null || contact.notifyFailures());
            contacts.save(e);
            contactIds.add(e.getId());
        }
        if (c.sourceType() == SourceType.FOLDER) {
            createInboundFolder(code);
        }
        audit.info("Partner {} created by {}: source={}, feed={}, enabled={}, contacts={}", code, by.principal(),
                c.sourceType(), c.feedType(), p.isEnabled(), contactIds);
        log.debug("create: code={} created with id={}", code, p.getId());
        return view(p);
    }

    /** API partners need a reachable base URL, pagination and auth; every other source must not send API settings. */
    private static List<String> apiSettingProblems(PartnerCreate c) {
        List<String> problems = new ArrayList<>();
        if (c.sourceType() == SourceType.API) {
            if (c.apiBaseUrl() == null || c.apiBaseUrl().isBlank()) {
                problems.add("apiBaseUrl is required for sourceType API");
            } else if (!isHttpUrl(c.apiBaseUrl().trim())) {
                problems.add("apiBaseUrl must be an absolute http or https URL");
            }
            if (c.apiPagination() == null) {
                problems.add("apiPagination (PAGE or CURSOR) is required for sourceType API");
            }
            if (c.apiAuthType() == null) {
                problems.add("apiAuthType (NONE, API_KEY or BEARER) is required for sourceType API");
            } else if (c.apiAuthType() != ApiAuthType.NONE && (c.apiSecretRef() == null || c.apiSecretRef().isBlank())) {
                problems.add("apiSecretRef is required when apiAuthType is " + c.apiAuthType());
            } else if (c.apiAuthType() == ApiAuthType.NONE && c.apiSecretRef() != null) {
                problems.add("apiSecretRef must be left out when apiAuthType is NONE");
            }
        } else {
            List<String> sent = new ArrayList<>();
            if (c.apiBaseUrl() != null) sent.add("apiBaseUrl");
            if (c.apiPagination() != null) sent.add("apiPagination");
            if (c.apiPageSize() != null) sent.add("apiPageSize");
            if (c.apiAuthType() != null) sent.add("apiAuthType");
            if (c.apiSecretRef() != null) sent.add("apiSecretRef");
            if (!sent.isEmpty()) {
                problems.add(String.join(", ", sent) + " only apply to sourceType API (this partner is " + c.sourceType() + ")");
            }
        }
        return problems;
    }

    private static boolean isHttpUrl(String url) {
        try {
            URI uri = URI.create(url);
            return uri.getHost() != null && ("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /** inbound/{CODE}/ so the operator can drop the first file straight away (the poller also copes without it). */
    private void createInboundFolder(String code) {
        Path dir = props.folder().root().resolve(code);
        try {
            Files.createDirectories(dir);
            log.debug("createInboundFolder: {} ready", dir.toAbsolutePath());
        } catch (IOException e) {
            log.warn("Partner {} created, but its inbound folder {} could not be created: {}", code, dir.toAbsolutePath(), e.getMessage());
        }
    }

    @Override
    public PartnerView update(String code, PartnerUpdate u, AccessScope by) {
        log.debug("update: code={}, version={}", code, u.version());
        PartnerEntity p = find(code);
        if (u.version() != null && u.version() != p.getVersion()) {
            throw new BusinessException(409, "VERSION_CONFLICT", "Partner was changed by someone else; reload and retry");
        }
        if (u.name() != null) p.setName(u.name());
        if (u.feedType() != null) p.setFeedType(u.feedType());
        if (u.sourceType() != null) p.setSourceType(u.sourceType());
        if (u.apiBaseUrl() != null) p.setApiBaseUrl(u.apiBaseUrl());
        if (u.apiPagination() != null) p.setApiPagination(u.apiPagination());
        if (u.apiPageSize() != null) p.setApiPageSize(u.apiPageSize());
        if (u.apiAuthType() != null) p.setApiAuthType(u.apiAuthType());
        if (u.apiSecretRef() != null) p.setApiSecretRef(u.apiSecretRef());
        if (u.rejectThresholdPct() != null) p.setRejectThresholdPct(u.rejectThresholdPct());
        if (u.deactivationGuardPct() != null) p.setDeactivationGuardPct(u.deactivationGuardPct());
        if (u.summaryMode() != null) p.setSummaryMode(u.summaryMode());
        if (u.enabled() != null) p.setEnabled(u.enabled());
        p.setUpdatedBy(by.principal());
        partners.saveAndFlush(p);
        audit.info("Partner {} updated by {}: {}", code, by.principal(), u);
        log.debug("update: code={} updated", code);
        return view(p);
    }

    @Transactional(readOnly = true)
    @Override
    public List<ContactView> contacts(String code) {
        log.debug("contacts: code={}", code);
        List<ContactView> result = contacts.findByPartnerIdOrderByName(find(code).getId()).stream().map(PartnerAdminServiceImpl::view).toList();
        log.debug("contacts: code={}, count={}", code, result.size());
        return result;
    }

    @Override
    public ContactView addContact(String code, ContactCreate c, AccessScope by) {
        log.debug("addContact: code={}", code);
        PartnerEntity p = find(code);
        if (contacts.existsByPartnerIdAndEmail(p.getId(), c.email())) {
            throw new BusinessException(409, "CONTACT_EXISTS", "Contact " + c.email() + " already exists for " + code);
        }
        PartnerContactEntity e = new PartnerContactEntity();
        e.setPartnerId(p.getId());
        e.setName(c.name());
        e.setEmail(c.email());
        e.setNotifySummary(c.notifySummary() == null || c.notifySummary());
        e.setNotifyFailures(c.notifyFailures() == null || c.notifyFailures());
        contacts.save(e);
        audit.info("Contact {} added to partner {} by {}", e.getId(), code, by.principal());
        log.debug("addContact: code={}, contactId={} added", code, e.getId());
        return view(e);
    }

    @Override
    public void deleteContact(String code, Long contactId, AccessScope by) {
        log.debug("deleteContact: code={}, contactId={}", code, contactId);
        PartnerEntity p = find(code);
        PartnerContactEntity e = contacts.findByIdAndPartnerId(contactId, p.getId())
                .orElseThrow(() -> new NotFoundException("Contact " + contactId + " not found"));
        contacts.delete(e);
        audit.info("Contact {} removed from partner {} by {}", contactId, code, by.principal());
        log.debug("deleteContact: code={}, contactId={} removed", code, contactId);
    }

    private PartnerEntity find(String code) {
        return partners.findByCode(code.trim().toUpperCase()).orElseThrow(() -> new NotFoundException("Partner " + code + " not found"));
    }

    private static PartnerView view(PartnerEntity p) {
        return new PartnerView(p.getCode(), p.getName(), p.getFeedType().dbValue(), p.getSourceType().dbValue(),
                p.getApiBaseUrl(), p.getApiPagination() == null ? null : p.getApiPagination().dbValue(),
                p.getApiPageSize(), p.getApiAuthType().dbValue(), p.getApiSecretRef(), p.getRejectThresholdPct(),
                p.getDeactivationGuardPct(), p.getSummaryMode().dbValue(), p.isEnabled(), p.getVersion());
    }

    private static ContactView view(PartnerContactEntity c) {
        return new ContactView(c.getId(), c.getName(), c.getEmail(), c.isNotifySummary(), c.isNotifyFailures());
    }
}
