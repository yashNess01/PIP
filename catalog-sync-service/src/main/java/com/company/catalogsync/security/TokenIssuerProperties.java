package com.company.catalogsync.security;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * Built-in token issuer for machines without an identity provider (laptop profiles local-fs and aws-dev).
 * A client trades its API key for a short-lived JWT signed with HS256. Off by default; never on in the aws profile,
 * where Cognito issues the tokens.
 *
 * @param enabled turn the issuer and POST /api/v1/auth/token on
 * @param secret  HMAC key, at least 32 characters (set LOCAL_JWT_SECRET)
 * @param ttl     token lifetime
 * @param issuer  value of the iss claim, checked on every request
 */
@Validated
@ConfigurationProperties("catalog-sync.security.token-issuer")
public record TokenIssuerProperties(@DefaultValue("false") boolean enabled,
                                    @DefaultValue("change-me-local-only-secret-at-least-32-chars") @NotBlank String secret,
                                    @DefaultValue("60m") @NotNull Duration ttl,
                                    @DefaultValue("catalog-sync-local") @NotBlank String issuer) {
}
