package com.company.catalogsync.dto.request;

import jakarta.validation.constraints.NotBlank;

/** Body of POST /api/v1/auth/forgot-password. */
public record ForgotPasswordRequest(@NotBlank(message = "is required") String email) {
}
