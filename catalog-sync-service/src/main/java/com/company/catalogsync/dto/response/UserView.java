package com.company.catalogsync.dto.response;

import java.time.Instant;

/** A login user without any password data. */
public record UserView(String email, String name, String role, String partnerCode, boolean enabled,
                       boolean mustChangePassword, Instant lastLoginAt, Instant passwordChangedAt, Instant createdAt) {
}
