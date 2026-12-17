package com.company.catalogsync.service.impl;

import com.company.catalogsync.dto.response.TokenResponse;
import com.company.catalogsync.entity.ApiClientEntity;
import com.company.catalogsync.enums.Role;
import com.company.catalogsync.exception.BusinessException;
import com.company.catalogsync.repository.ApiClientRepository;
import com.company.catalogsync.repository.PartnerRepository;
import com.company.catalogsync.security.TokenIssuerProperties;
import com.company.catalogsync.service.AuthTokenService;
import com.company.catalogsync.util.RecordHasher;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;

/** Built-in token issuer: API key in, short-lived HS256 JWT out. Only present when the issuer is enabled. */
@Service
@RequiredArgsConstructor
@ConditionalOnProperty(name = "catalog-sync.security.token-issuer.enabled", havingValue = "true")
@Slf4j
public class AuthTokenServiceImpl implements AuthTokenService {

    private static final Logger audit = LoggerFactory.getLogger("AUDIT");

    private final ApiClientRepository clients;
    private final PartnerRepository partners;
    private final JwtEncoder encoder;
    private final TokenIssuerProperties props;

    @Override
    @Transactional(readOnly = true)
    public TokenResponse issue(String apiKey) {
        log.debug("issue: issuing a token for the supplied API key");
        Instant now = Instant.now();
        String hash = RecordHasher.sha256Hex(apiKey.trim().getBytes(StandardCharsets.UTF_8));
        ApiClientEntity c = clients.findByAnyKeyHash(hash)
                .filter(x -> x.acceptsKeyHash(hash, now))
                .filter(x -> x.isEnabled() && x.getRevokedAt() == null)
                .filter(x -> x.getExpiresAt() == null || x.getExpiresAt().isAfter(now))
                .orElseThrow(() -> new BusinessException(401, "INVALID_API_KEY", "The API key is unknown, disabled or expired"));
        String partnerCode = null;
        if (c.getRole() == Role.PARTNER) {
            partnerCode = c.getPartnerId() == null ? null
                    : partners.findById(c.getPartnerId()).map(p -> p.getCode()).orElse(null);
            if (partnerCode == null) {
                throw new BusinessException(401, "INVALID_API_KEY", "The partner key is not linked to a partner");
            }
        }
        Instant expires = now.plus(props.ttl());
        JwtClaimsSet.Builder claims = JwtClaimsSet.builder()
                .issuer(props.issuer())
                .subject(c.getClientId())
                .issuedAt(now)
                .expiresAt(expires)
                .claim("preferred_username", c.getClientId())
                .claim("roles", List.of(c.getRole().name()));
        if (partnerCode != null) {
            claims.claim("partner_code", partnerCode);
        }
        String token = encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims.build()))
                .getTokenValue();
        audit.info("token issued client={} role={} expires={}", c.getClientId(), c.getRole(), expires);
        log.debug("issue: clientId={}, role={}, partnerCode={}, expires={}", c.getClientId(), c.getRole(), partnerCode, expires);
        return new TokenResponse(token, "Bearer", props.ttl().toSeconds(), c.getRole().name(), partnerCode);
    }
}
