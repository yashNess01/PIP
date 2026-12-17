package com.company.catalogsync.dto.response;

import java.time.Instant;

public record ApiClientView(String clientId, String name, String role, String partnerCode, boolean enabled,
                         Instant expiresAt, Instant lastUsedAt, Instant createdAt, Instant revokedAt,
                         /** Set while a rotated-out key is still in its grace period. */
                         Instant previousKeyExpiresAt) {
}
