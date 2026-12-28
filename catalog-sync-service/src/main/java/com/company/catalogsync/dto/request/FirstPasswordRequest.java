package com.company.catalogsync.dto.request;

import jakarta.validation.constraints.NotBlank;

/**
 * Body of POST /api/v1/auth/first-password: replace the temporary password an admin gave you.
 * confirmPassword must be the same as newPassword (else 400 PASSWORD_MISMATCH).
 */
public record FirstPasswordRequest(@NotBlank(message = "is required") String email,
                                   @NotBlank(message = "is required") String temporaryPassword,
                                   @NotBlank(message = "is required") String newPassword,
                                   @NotBlank(message = "is required") String confirmPassword) {
}
