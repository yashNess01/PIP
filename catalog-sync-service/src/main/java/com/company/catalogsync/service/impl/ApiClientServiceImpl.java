package com.company.catalogsync.service.impl;

import com.company.catalogsync.config.CatalogSyncProperties;
import com.company.catalogsync.dto.request.ApiClientCreate;
import com.company.catalogsync.dto.response.ApiClientCreated;
import com.company.catalogsync.dto.response.ApiClientView;
import com.company.catalogsync.entity.ApiClientEntity;
import com.company.catalogsync.entity.PartnerEntity;
import com.company.catalogsync.enums.Role;
import com.company.catalogsync.exception.BusinessException;
import com.company.catalogsync.exception.NotFoundException;
import com.company.catalogsync.model.AccessScope;
import com.company.catalogsync.repository.ApiClientRepository;
import com.company.catalogsync.repository.PartnerRepository;
import com.company.catalogsync.service.ApiClientService;
import com.company.catalogsync.util.RecordHasher;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.List;

/** Machine clients: keys are 32 random bytes, shown once, stored only as SHA-256 hashes. */
@Service
@Transactional
@RequiredArgsConstructor
@Slf4j
public class ApiClientServiceImpl implements ApiClientService {

    private static final Logger audit = LoggerFactory.getLogger("AUDIT");
    private static final SecureRandom RANDOM = new SecureRandom();

    private final ApiClientRepository clients;
    private final PartnerRepository partners;
    private final CatalogSyncProperties props;

    @Override
    public ApiClientCreated create(ApiClientCreate c, AccessScope by) {
        log.debug("create: clientId={}, role={}, partnerCode={}", c.clientId(), c.role(), c.partnerCode());
        if (clients.findByClientId(c.clientId()).isPresent()) {
            throw new BusinessException(409, "CLIENT_EXISTS", "Client " + c.clientId() + " already exists");
        }
        Long partnerId = null;
        if (c.role() == Role.PARTNER) {
            if (c.partnerCode() == null) {
                throw new BusinessException(400, "PARTNER_REQUIRED", "PARTNER clients need a partnerCode");
            }
            partnerId = partners.findByCode(c.partnerCode().toUpperCase()).map(PartnerEntity::getId)
                    .orElseThrow(() -> new NotFoundException("Partner " + c.partnerCode() + " not found"));
        }
        String key = newKey();
        ApiClientEntity e = new ApiClientEntity();
        e.setClientId(c.clientId());
        e.setName(c.name() == null ? c.clientId() : c.name());
        e.setKeyHash(hash(key));
        e.setRole(c.role());
        e.setPartnerId(partnerId);
        e.setEnabled(true);
        e.setExpiresAt(c.expiresAt());
        e.setCreatedBy(by.principal());
        clients.save(e);
        audit.info("API client {} ({}) created by {}", c.clientId(), c.role(), by.principal());
        log.debug("create: clientId={} created", c.clientId());
        return new ApiClientCreated(c.clientId(), key, c.role().dbValue(), c.partnerCode(), c.expiresAt(), null);
    }

    /**
     * Issues a new key. The previous key keeps working for the rotation grace period
     * (catalog-sync.retention.rotated-key-grace, default 7 days) and is then refused automatically.
     * Rotating again during the grace period retires the key before it at once: only the last previous key is kept.
     */
    @Override
    public ApiClientCreated rotate(String clientId, AccessScope by) {
        log.debug("rotate: clientId={}", clientId);
        ApiClientEntity e = find(clientId);
        String key = newKey();
        Instant previousExpires = Instant.now().plus(props.retention().rotatedKeyGrace());
        e.setSecondaryKeyHash(e.getKeyHash());
        e.setSecondaryKeyExpiresAt(previousExpires);
        e.setKeyHash(hash(key));
        audit.info("API client {} key rotated by {}; previous key works until {}", clientId, by.principal(), previousExpires);
        log.debug("rotate: clientId={} rotated", clientId);
        return new ApiClientCreated(clientId, key, e.getRole().dbValue(), partnerCode(e), e.getExpiresAt(), previousExpires);
    }

    @Override
    public void revoke(String clientId, AccessScope by) {
        log.debug("revoke: clientId={}", clientId);
        ApiClientEntity e = find(clientId);
        e.setEnabled(false);
        e.setRevokedAt(Instant.now());
        audit.info("API client {} revoked by {}", clientId, by.principal());
        log.debug("revoke: clientId={} revoked", clientId);
    }

    @Transactional(readOnly = true)
    @Override
    public List<ApiClientView> list() {
        log.debug("list: fetching API clients");
        List<ApiClientView> result = clients.findAll().stream().map(c -> new ApiClientView(c.getClientId(), c.getName(), c.getRole().dbValue(),
                partnerCode(c), c.isEnabled(), c.getExpiresAt(), c.getLastUsedAt(), c.getCreatedAt(), c.getRevokedAt(),
                c.getSecondaryKeyHash() == null ? null : c.getSecondaryKeyExpiresAt())).toList();
        log.debug("list: returned {} clients", result.size());
        return result;
    }

    /** Clears previous keys whose rotation grace has ended (auth already refuses them); one AUDIT line each. */
    @Override
    public int clearExpiredPreviousKeys() {
        Instant now = Instant.now();
        List<ApiClientEntity> expired = clients.findExpiredPreviousKeys(now);
        for (ApiClientEntity e : expired) {
            audit.info("API client {} previous key expired at {} (rotation grace over) and was removed", e.getClientId(),
                    e.getSecondaryKeyExpiresAt());
            e.setSecondaryKeyHash(null);
            e.setSecondaryKeyExpiresAt(null);
        }
        return expired.size();
    }

    private String partnerCode(ApiClientEntity c) {
        return c.getPartnerId() == null ? null : partners.findById(c.getPartnerId()).map(PartnerEntity::getCode).orElse(null);
    }

    private ApiClientEntity find(String clientId) {
        return clients.findByClientId(clientId).orElseThrow(() -> new NotFoundException("Client " + clientId + " not found"));
    }

    static String newKey() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return "ck_" + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String hash(String key) {
        return RecordHasher.sha256Hex(key.getBytes(StandardCharsets.UTF_8));
    }
}
