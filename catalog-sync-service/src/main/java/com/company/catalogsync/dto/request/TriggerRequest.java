package com.company.catalogsync.dto.request;

import jakarta.validation.constraints.NotBlank;

public record TriggerRequest(@NotBlank(message = "is required") String partnerCode) {
}
