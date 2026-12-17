package com.company.catalogsync.dto.request;

import jakarta.validation.constraints.NotBlank;

/** Body of POST /api/v1/auth/token: the client's API key. */
public record TokenRequest(@NotBlank(message = "is required") String apiKey) {
}
