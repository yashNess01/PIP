package com.company.catalogsync.dto.response;

/** The temporary password is returned only here, once. The user must replace it at first login. */
public record UserCreated(String email, String name, String role, String partnerCode, String temporaryPassword,
                          boolean mustChangePassword) {
}
