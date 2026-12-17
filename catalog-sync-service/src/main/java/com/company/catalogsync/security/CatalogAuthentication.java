package com.company.catalogsync.security;

import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.util.List;

/** Authentication carrying a {@link CatalogPrincipal}; authority is ROLE_{role}. */
public class CatalogAuthentication extends AbstractAuthenticationToken {

    private final CatalogPrincipal principal;

    public CatalogAuthentication(CatalogPrincipal principal) {
        super(List.of(new SimpleGrantedAuthority("ROLE_" + principal.role().name())));
        this.principal = principal;
        setAuthenticated(true);
    }

    @Override
    public Object getCredentials() {
        return "";
    }

    @Override
    public CatalogPrincipal getPrincipal() {
        return principal;
    }

    @Override
    public String getName() {
        return principal.name();
    }
}
