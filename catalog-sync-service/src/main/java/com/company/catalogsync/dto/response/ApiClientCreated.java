package com.company.catalogsync.dto.response;

import java.time.Instant;

/** The plain key is returned only here, once. */
public record ApiClientCreated(String clientId, String apiKey, String role, String partnerCode, Instant expiresAt,
                               /** After a rotation: the previous key keeps working until this time, then it is refused. */
                               Instant previousKeyExpiresAt) {
}
