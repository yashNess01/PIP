package com.company.catalogsync.security;

import com.company.catalogsync.enums.Role;
import com.company.catalogsync.model.AccessScope;

/** The authenticated caller, from an API key or a JWT. */
public record CatalogPrincipal(String name, Role role, Long partnerId, String authType) {

    public AccessScope toScope() {
        return new AccessScope(name, role, partnerId);
    }
}
