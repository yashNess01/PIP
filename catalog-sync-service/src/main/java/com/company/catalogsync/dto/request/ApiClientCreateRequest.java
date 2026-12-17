package com.company.catalogsync.dto.request;

import com.company.catalogsync.enums.Role;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import java.time.Instant;

public record ApiClientCreateRequest(@NotBlank(message = "is required")
        @Pattern(regexp = "[a-z0-9-]{3,100}",
                message = "must be 3-100 characters: lowercase letters a-z, digits 0-9 and hyphens (for example yousta-local)")
        String clientId, String name,
                            @NotNull(message = "is required: ADMIN, OPERATOR, VIEWER or PARTNER") Role role, String partnerCode, Instant expiresAt) {
}
