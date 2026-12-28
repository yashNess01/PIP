package com.company.catalogsync.security;

import com.company.catalogsync.enums.Role;
import com.company.catalogsync.entity.AppUserEntity;
import com.company.catalogsync.repository.AppUserRepository;
import com.company.catalogsync.repository.PartnerRepository;

import lombok.RequiredArgsConstructor;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.oauth2.jwt.Jwt;

import java.time.Instant;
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
    private final AppUserRepository users;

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
        if ("password".equals(jwt.getClaimAsString("auth"))) {
            checkUserStillAllowed(jwt);
        }
        String authType = "password".equals(jwt.getClaimAsString("auth")) ? "password" : "jwt";
        return new CatalogAuthentication(new CatalogPrincipal(name, role, partnerId, authType));
    }

    /**
     * A token from email login is checked against app_user on every call: refused when the user was deleted or
     * disabled, when the password changed after the token was issued (admin reset or "forgot password"), or when the
     * user logged out after it was issued.
     */
    private void checkUserStillAllowed(Jwt jwt) {
        AppUserEntity u = users.findByEmail(jwt.getSubject())
                .orElseThrow(() -> new BadCredentialsException("This user no longer exists"));
        if (!u.isEnabled()) {
            throw new BadCredentialsException("This user is disabled");
        }
        Instant issued = jwt.getIssuedAt();
        Instant changed = u.getPasswordChangedAt();
        // compared in whole seconds: the token's iat has no milliseconds
        if (issued != null && changed != null && issued.getEpochSecond() < changed.getEpochSecond()) {
            throw new BadCredentialsException("The password changed after this token was issued; log in again");
        }
        Instant validAfter = u.getTokensValidAfter();
        if (issued != null && validAfter != null && issued.getEpochSecond() < validAfter.getEpochSecond()) {
            throw new BadCredentialsException("You logged out; log in again");
        }
    }

    private static void addAll(List<String> target, Object claim) {
        if (claim instanceof Collection<?> c) {
            c.forEach(o -> target.add(String.valueOf(o)));
        }
    }
}
