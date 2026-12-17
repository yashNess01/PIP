package com.company.catalogsync.security;

import com.company.catalogsync.enums.Role;
import com.company.catalogsync.repository.PartnerRepository;

import lombok.RequiredArgsConstructor;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Maps a JWT (the built-in issuer locally, Cognito on AWS) to a {@link CatalogPrincipal}. Roles come from the
 * {@code roles} claim or Cognito's {@code cognito:groups};
 * the highest role wins. PARTNER users carry a {@code partner_code} claim.
 */
@RequiredArgsConstructor
public class JwtPrincipalConverter implements Converter<Jwt, AbstractAuthenticationToken> {

    private static final List<Role> PRECEDENCE = List.of(Role.ADMIN, Role.OPERATOR, Role.VIEWER, Role.PARTNER);
    private final PartnerRepository partners;

    @Override
    public AbstractAuthenticationToken convert(Jwt jwt) {
        List<String> roles = new ArrayList<>();
        addAll(roles, jwt.getClaim("roles"));
        addAll(roles, jwt.getClaim("cognito:groups"));
        Role role = PRECEDENCE.stream()
                .filter(r -> roles.stream().anyMatch(x -> x.toUpperCase(Locale.ROOT).replace("ROLE_", "").equals(r.name())))
                .findFirst()
                .orElseThrow(() -> new BadCredentialsException("Token has no catalog-sync role"));
        Long partnerId = null;
        if (role == Role.PARTNER) {
            String code = jwt.getClaimAsString("partner_code");
            partnerId = Optional.ofNullable(code).flatMap(c -> partners.findByCode(c.toUpperCase(Locale.ROOT)))
                    .map(p -> p.getId())
                    .orElseThrow(() -> new BadCredentialsException("PARTNER token without a known partner_code"));
        }
        String name = Optional.ofNullable(jwt.getClaimAsString("preferred_username")).orElse(jwt.getSubject());
        return new CatalogAuthentication(new CatalogPrincipal(name, role, partnerId, "jwt"));
    }

    private static void addAll(List<String> target, Object claim) {
        if (claim instanceof Collection<?> c) {
            c.forEach(o -> target.add(String.valueOf(o)));
        }
    }
}
