package com.company.catalogsync.dto.request;

import jakarta.validation.constraints.NotBlank;

/** Body of POST /api/v1/auth/login. */
public record LoginRequest(@NotBlank(message = "is required") String email,
                           @NotBlank(message = "is required") String password) {
}
