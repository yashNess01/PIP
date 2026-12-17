package com.company.catalogsync.security;

import com.company.catalogsync.model.AccessScope;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

/** Access to the caller of the current request. */
public final class CurrentUser {

    private CurrentUser() {
    }

    public static CatalogPrincipal principal() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof CatalogPrincipal p) {
            return p;
        }
        throw new IllegalStateException("No authenticated catalog-sync principal");
    }

    public static AccessScope scope() {
        return principal().toScope();
    }
}
