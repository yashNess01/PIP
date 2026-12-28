package com.company.catalogsync.dto.response;

import com.fasterxml.jackson.annotation.JsonProperty;

/** Answer of POST /api/v1/auth/first-password: a message, and the JWT so the user is logged in straight away. */
public record FirstPasswordResponse(String message,
                                    @JsonProperty("access_token") String accessToken,
                                    @JsonProperty("token_type") String tokenType,
                                    @JsonProperty("expires_in") long expiresIn,
                                    String role,
                                    @JsonProperty("partner_code") String partnerCode) {

    public static final String CHANGED = "Password changed successfully";

    public static FirstPasswordResponse of(TokenResponse t) {
        return new FirstPasswordResponse(CHANGED, t.accessToken(), t.tokenType(), t.expiresIn(), t.role(), t.partnerCode());
    }
}
