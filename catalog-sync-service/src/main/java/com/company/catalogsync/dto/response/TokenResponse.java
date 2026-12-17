package com.company.catalogsync.dto.response;

import com.fasterxml.jackson.annotation.JsonProperty;

/** OAuth2-style token response. */
public record TokenResponse(@JsonProperty("access_token") String accessToken,
                            @JsonProperty("token_type") String tokenType,
                            @JsonProperty("expires_in") long expiresIn,
                            String role,
                            @JsonProperty("partner_code") String partnerCode) {
}
