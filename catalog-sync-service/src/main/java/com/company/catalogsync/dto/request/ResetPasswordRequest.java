package com.company.catalogsync.dto.request;

import jakarta.validation.constraints.NotBlank;

/** Body of POST /api/v1/auth/reset-password: the token from the email and the new password. */
public record ResetPasswordRequest(@NotBlank(message = "is required") String token,
                                   @NotBlank(message = "is required") String newPassword) {
}
