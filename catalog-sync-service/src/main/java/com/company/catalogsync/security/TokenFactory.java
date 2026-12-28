package com.company.catalogsync.security;

import com.company.catalogsync.dto.response.TokenResponse;
import com.company.catalogsync.enums.Role;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;

/**
 * Builds the same HS256 JWT for people (email login) as the API-key exchange does, so every endpoint, role and
 * partner rule works the same for both. Only present when the built-in issuer is enabled.
 */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "catalog-sync.security.token-issuer.enabled", havingValue = "true")
public class TokenFactory {

    private final JwtEncoder encoder;
    private final TokenIssuerProperties props;

    public TokenResponse issue(String subject, Role role, String partnerCode) {
        Instant now = Instant.now();
        JwtClaimsSet.Builder claims = JwtClaimsSet.builder()
                .issuer(props.issuer())
                .subject(subject)
                .issuedAt(now)
                .expiresAt(now.plus(props.ttl()))
                .claim("preferred_username", subject)
                .claim("roles", List.of(role.name()))
                .claim("auth", "password");
        if (partnerCode != null) {
            claims.claim("partner_code", partnerCode);
        }
        String token = encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims.build()))
                .getTokenValue();
        return new TokenResponse(token, "Bearer", props.ttl().toSeconds(), role.name(), partnerCode);
    }
}
