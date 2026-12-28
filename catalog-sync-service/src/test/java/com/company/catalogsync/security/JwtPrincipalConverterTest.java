package com.company.catalogsync.security;

import com.company.catalogsync.entity.AppUserEntity;
import com.company.catalogsync.enums.Role;
import com.company.catalogsync.repository.AppUserRepository;
import com.company.catalogsync.repository.PartnerRepository;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.oauth2.jwt.Jwt;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("JwtPrincipalConverter: tokens from email login are checked against app_user on every call")
class JwtPrincipalConverterTest {

    private final PartnerRepository partners = mock(PartnerRepository.class);
    private final AppUserRepository users = mock(AppUserRepository.class);
    private final JwtPrincipalConverter converter = new JwtPrincipalConverter(partners, users);

    private static Jwt token(String subject, String auth, Instant issuedAt) {
        Jwt.Builder b = Jwt.withTokenValue("t").header("alg", "HS256").subject(subject)
                .claim("preferred_username", subject).claim("roles", List.of("OPERATOR"))
                .issuedAt(issuedAt).expiresAt(issuedAt.plusSeconds(3600));
        if (auth != null) {
            b.claim("auth", auth);
        }
        return b.build();
    }

    private AppUserEntity user(boolean enabled, Instant passwordChangedAt) {
        AppUserEntity u = new AppUserEntity();
        u.setEmail("ravi@example.com");
        u.setRole(Role.OPERATOR);
        u.setEnabled(enabled);
        u.setPasswordChangedAt(passwordChangedAt);
        when(users.findByEmail("ravi@example.com")).thenReturn(Optional.of(u));
        return u;
    }

    @Test
    void activeUserTokenWorks() {
        user(true, Instant.now().minusSeconds(600));

        var auth = converter.convert(token("ravi@example.com", "password", Instant.now()));

        assertThat(((CatalogPrincipal) auth.getPrincipal()).name()).isEqualTo("ravi@example.com");
    }

    @Test
    void disabledOrDeletedUserTokenStopsWorking() {
        user(false, null);
        assertThatThrownBy(() -> converter.convert(token("ravi@example.com", "password", Instant.now())))
                .isInstanceOf(BadCredentialsException.class).hasMessageContaining("disabled");

        when(users.findByEmail("ravi@example.com")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> converter.convert(token("ravi@example.com", "password", Instant.now())))
                .isInstanceOf(BadCredentialsException.class).hasMessageContaining("no longer exists");
    }

    @Test
    void tokenFromBeforeAPasswordChangeStopsWorking() {
        Instant changed = Instant.now();
        user(true, changed);

        assertThatThrownBy(() -> converter.convert(token("ravi@example.com", "password", changed.minusSeconds(60))))
                .isInstanceOf(BadCredentialsException.class).hasMessageContaining("password changed");
        // a token issued in the same second as the change (the one first-password returns) still works
        assertThat(converter.convert(token("ravi@example.com", "password", Instant.ofEpochSecond(changed.getEpochSecond()))))
                .isNotNull();
    }

    @Test
    void tokenFromBeforeLogoutStopsWorkingAndANewLoginWorks() {
        Instant loggedOut = Instant.now();
        AppUserEntity u = user(true, null);
        u.setTokensValidAfter(loggedOut);

        assertThatThrownBy(() -> converter.convert(token("ravi@example.com", "password", loggedOut.minusSeconds(5))))
                .isInstanceOf(BadCredentialsException.class).hasMessageContaining("logged out");
        var auth = converter.convert(token("ravi@example.com", "password", Instant.ofEpochSecond(loggedOut.getEpochSecond())));
        assertThat(((CatalogPrincipal) auth.getPrincipal()).authType()).isEqualTo("password");
    }

    @Test
    void apiKeyTokensAreNotLookedUpInAppUser() {
        var auth = converter.convert(token("local-operator", null, Instant.now()));

        verify(users, never()).findByEmail(any());
        assertThat(((CatalogPrincipal) auth.getPrincipal()).authType()).isEqualTo("jwt");
    }
}
