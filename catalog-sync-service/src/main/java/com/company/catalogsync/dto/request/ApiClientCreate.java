package com.company.catalogsync.dto.request;

import com.company.catalogsync.enums.Role;

import java.time.Instant;

public record ApiClientCreate(String clientId, String name, Role role, String partnerCode, Instant expiresAt) {
}
