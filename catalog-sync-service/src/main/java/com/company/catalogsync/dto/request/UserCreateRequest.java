package com.company.catalogsync.dto.request;

import com.company.catalogsync.enums.Role;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Body of POST /api/v1/users (ADMIN): a person who logs in with email + password. */
public record UserCreateRequest(@NotBlank(message = "is required") @Email(message = "must be an email address")
                                @Size(max = 254, message = "must be at most 254 characters") String email,
                                @Size(max = 150, message = "must be at most 150 characters") String name,
                                @NotNull(message = "is required: ADMIN, OPERATOR, VIEWER or PARTNER") Role role,
                                String partnerCode) {
}
