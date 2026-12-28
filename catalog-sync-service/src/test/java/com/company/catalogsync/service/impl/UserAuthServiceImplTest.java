package com.company.catalogsync.service.impl;

import com.company.catalogsync.dto.response.TokenResponse;
import com.company.catalogsync.entity.AppUserEntity;
import com.company.catalogsync.entity.PartnerEntity;
import com.company.catalogsync.entity.PasswordResetTokenEntity;
import com.company.catalogsync.enums.Role;
import com.company.catalogsync.exception.BusinessException;
import com.company.catalogsync.ingestion.RateLimiter;
import com.company.catalogsync.notification.PasswordResetMailer;
import com.company.catalogsync.repository.AppUserRepository;
import com.company.catalogsync.repository.PartnerRepository;
import com.company.catalogsync.repository.PasswordResetTokenRepository;
import com.company.catalogsync.security.TokenFactory;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("UserAuthService: email + password login, first password, forgot and reset password")
class UserAuthServiceImplTest {

    private final AppUserRepository users = mock(AppUserRepository.class);
    private final PartnerRepository partners = mock(PartnerRepository.class);
    private final PasswordResetTokenRepository resetTokens = mock(PasswordResetTokenRepository.class);
    private final PasswordEncoder encoder = new BCryptPasswordEncoder(4);
    private final TokenFactory tokens = mock(TokenFactory.class);
    private final PasswordResetMailer mailer = mock(PasswordResetMailer.class);
    private final RateLimiter rateLimiter = mock(RateLimiter.class);
    private UserAuthServiceImpl service;
    private AppUserEntity ravi;

    @BeforeEach
    void setUp() {
        service = new UserAuthServiceImpl(users, partners, resetTokens, encoder, tokens, mailer, rateLimiter, Duration.ofMinutes(30));
        ravi = user("ravi@example.com", "Summer2026x", Role.OPERATOR, false);
        when(users.findByEmail("ravi@example.com")).thenReturn(Optional.of(ravi));
        when(users.findByEmail("nobody@example.com")).thenReturn(Optional.empty());
        when(tokens.issue(anyString(), any(), any())).thenAnswer(i ->
                new TokenResponse("jwt-for-" + i.getArgument(0), "Bearer", 3600, ((Role) i.getArgument(1)).name(), i.getArgument(2)));
    }

    private AppUserEntity user(String email, String password, Role role, boolean mustChange) {
        AppUserEntity u = new AppUserEntity();
        u.setId(1L);
        u.setEmail(email);
        u.setName("Ravi");
        u.setPasswordHash(encoder.encode(password));
        u.setRole(role);
        u.setEnabled(true);
        u.setMustChangePassword(mustChange);
        return u;
    }

    private static String code(Throwable t) {
        return ((BusinessException) t).code();
    }

    // ---------------------------------------------------------------- login

    @Test
    void rightPasswordGivesTheSameKindOfTokenAsAnApiKey() {
        TokenResponse t = service.login("ravi@example.com", "Summer2026x");

        assertThat(t.accessToken()).isEqualTo("jwt-for-ravi@example.com");
        assertThat(t.role()).isEqualTo("OPERATOR");
        assertThat(ravi.getLastLoginAt()).isNotNull();
        verify(rateLimiter).checkLogin("ravi@example.com");
    }

    @Test
    void emailIsNotCaseOrSpaceSensitive() {
        assertThat(service.login("  RAVI@Example.COM ", "Summer2026x").accessToken()).isEqualTo("jwt-for-ravi@example.com");
    }

    @Test
    void wrongPasswordAndUnknownEmailGetTheSameAnswer() {
        assertThatThrownBy(() -> service.login("ravi@example.com", "wrong-pass1"))
                .satisfies(e -> assertThat(code(e)).isEqualTo("INVALID_CREDENTIALS"))
                .hasMessage(UserAuthServiceImpl.WRONG_LOGIN);
        assertThatThrownBy(() -> service.login("nobody@example.com", "Summer2026x"))
                .satisfies(e -> assertThat(code(e)).isEqualTo("INVALID_CREDENTIALS"))
                .hasMessage(UserAuthServiceImpl.WRONG_LOGIN);
        verify(tokens, never()).issue(anyString(), any(), any());
        assertThat(ravi.getLastLoginAt()).isNull();
    }

    @Test
    void passwordIsCaseSensitive() {
        assertThatThrownBy(() -> service.login("ravi@example.com", "SUMMER2026X"))
                .satisfies(e -> assertThat(code(e)).isEqualTo("INVALID_CREDENTIALS"));
    }

    @Test
    void disabledUserCannotLogIn() {
        ravi.setEnabled(false);

        assertThatThrownBy(() -> service.login("ravi@example.com", "Summer2026x"))
                .satisfies(e -> assertThat(code(e)).isEqualTo("USER_DISABLED"));
    }

    @Test
    void temporaryPasswordMustBeReplacedBeforeLogin() {
        ravi.setMustChangePassword(true);

        assertThatThrownBy(() -> service.login("ravi@example.com", "Summer2026x"))
                .satisfies(e -> assertThat(code(e)).isEqualTo("PASSWORD_CHANGE_REQUIRED"));
        verify(tokens, never()).issue(anyString(), any(), any());
    }

    @Test
    void partnerUserGetsItsPartnerCodeInTheToken() {
        AppUserEntity p = user("data@zudio.example", "Zudio2026xx", Role.PARTNER, false);
        p.setPartnerId(7L);
        PartnerEntity zudio = new PartnerEntity();
        zudio.setCode("ZUDIO");
        when(users.findByEmail("data@zudio.example")).thenReturn(Optional.of(p));
        when(partners.findById(7L)).thenReturn(Optional.of(zudio));

        TokenResponse t = service.login("data@zudio.example", "Zudio2026xx");

        assertThat(t.role()).isEqualTo("PARTNER");
        assertThat(t.partnerCode()).isEqualTo("ZUDIO");
    }

    @Test
    void partnerUserWhosePartnerIsGoneCannotLogIn() {
        AppUserEntity p = user("old@gone.example", "Zudio2026xx", Role.PARTNER, false);
        p.setPartnerId(99L);
        when(users.findByEmail("old@gone.example")).thenReturn(Optional.of(p));
        when(partners.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.login("old@gone.example", "Zudio2026xx"))
                .satisfies(e -> assertThat(code(e)).isEqualTo("USER_DISABLED"));
    }

    // ---------------------------------------------------------------- first password

    @Test
    void firstPasswordReplacesTheTemporaryOneAndLogsIn() {
        ravi.setPasswordHash(encoder.encode("TempPass1234"));
        ravi.setMustChangePassword(true);

        TokenResponse t = service.setFirstPassword("ravi@example.com", "TempPass1234", "MyOwnPass2026", "MyOwnPass2026");

        assertThat(t.accessToken()).isEqualTo("jwt-for-ravi@example.com");
        assertThat(ravi.isMustChangePassword()).isFalse();
        assertThat(ravi.getPasswordChangedAt()).isNotNull();
        assertThat(encoder.matches("MyOwnPass2026", ravi.getPasswordHash())).isTrue();
        assertThat(encoder.matches("TempPass1234", ravi.getPasswordHash())).isFalse();
    }

    @Test
    void firstPasswordNeedsTheRightTemporaryPassword() {
        ravi.setPasswordHash(encoder.encode("TempPass1234"));
        ravi.setMustChangePassword(true);

        assertThatThrownBy(() -> service.setFirstPassword("ravi@example.com", "guess123456", "MyOwnPass2026", "MyOwnPass2026"))
                .satisfies(e -> assertThat(code(e)).isEqualTo("INVALID_CREDENTIALS"));
        assertThat(ravi.isMustChangePassword()).isTrue();
    }

    @Test
    void firstPasswordMustBeStrongAndNew() {
        ravi.setPasswordHash(encoder.encode("TempPass1234"));
        ravi.setMustChangePassword(true);

        assertThatThrownBy(() -> service.setFirstPassword("ravi@example.com", "TempPass1234", "short1", "short1"))
                .satisfies(e -> assertThat(code(e)).isEqualTo("WEAK_PASSWORD"));
        assertThatThrownBy(() -> service.setFirstPassword("ravi@example.com", "TempPass1234", "TempPass1234", "TempPass1234"))
                .satisfies(e -> assertThat(code(e)).isEqualTo("WEAK_PASSWORD"));
        assertThat(ravi.isMustChangePassword()).isTrue();
    }

    @Test
    void confirmPasswordMustMatch() {
        ravi.setPasswordHash(encoder.encode("TempPass1234"));
        ravi.setMustChangePassword(true);

        assertThatThrownBy(() -> service.setFirstPassword("ravi@example.com", "TempPass1234", "MyOwnPass2026", "MyOwnPass2027"))
                .satisfies(e -> assertThat(code(e)).isEqualTo("PASSWORD_MISMATCH"));
        assertThat(ravi.isMustChangePassword()).isTrue();
        assertThat(encoder.matches("TempPass1234", ravi.getPasswordHash())).isTrue();
    }

    @Test
    void firstPasswordOnlyOnce() {
        assertThatThrownBy(() -> service.setFirstPassword("ravi@example.com", "Summer2026x", "Another2026x", "Another2026x"))
                .satisfies(e -> assertThat(code(e)).isEqualTo("PASSWORD_ALREADY_SET"));
    }

    // ---------------------------------------------------------------- forgot and reset

    @Test
    void forgotPasswordForUnknownEmailSendsNothingAndDoesNotFail() {
        service.forgotPassword("nobody@example.com");

        verify(resetTokens, never()).save(any());
        verify(mailer, never()).sendInBackground(anyString(), anyString(), anyString(), any());
        verify(rateLimiter).checkPasswordReset("nobody@example.com");
    }

    @Test
    void forgotPasswordForDisabledUserSendsNothing() {
        ravi.setEnabled(false);

        service.forgotPassword("ravi@example.com");

        verify(resetTokens, never()).save(any());
    }

    @Test
    void forgotPasswordStoresOnlyTheHashAndEmailsTheToken() {
        Instant before = Instant.now();

        service.forgotPassword("Ravi@example.com");

        ArgumentCaptor<PasswordResetTokenEntity> saved = ArgumentCaptor.forClass(PasswordResetTokenEntity.class);
        verify(resetTokens).save(saved.capture());
        ArgumentCaptor<String> mailed = ArgumentCaptor.forClass(String.class);
        verify(mailer).sendInBackground(eq("ravi@example.com"), eq("Ravi"), mailed.capture(), any());
        String token = mailed.getValue();
        assertThat(token).hasSizeGreaterThanOrEqualTo(43); // 32 random bytes
        assertThat(saved.getValue().getTokenHash()).isEqualTo(UserAuthServiceImpl.hash(token)).isNotEqualTo(token);
        assertThat(saved.getValue().getExpiresAt()).isBetween(before.plus(Duration.ofMinutes(30)), Instant.now().plus(Duration.ofMinutes(30)));
        verify(resetTokens).retireOpenTokens(eq(1L), any()); // an older link stops working
    }

    @Test
    void resetWithAGoodTokenChangesThePasswordAndUsesTheToken() {
        PasswordResetTokenEntity t = token("good-token", Instant.now().plusSeconds(600), null);
        when(resetTokens.findByTokenHash(UserAuthServiceImpl.hash("good-token"))).thenReturn(Optional.of(t));
        when(users.findById(1L)).thenReturn(Optional.of(ravi));
        ravi.setMustChangePassword(true);

        service.resetPassword("good-token", "BrandNew2026");

        assertThat(encoder.matches("BrandNew2026", ravi.getPasswordHash())).isTrue();
        assertThat(ravi.isMustChangePassword()).isFalse();
        verify(resetTokens).retireOpenTokens(eq(1L), any());
    }

    @Test
    void usedExpiredOrUnknownTokenIsRefused() {
        when(resetTokens.findByTokenHash(UserAuthServiceImpl.hash("used")))
                .thenReturn(Optional.of(token("used", Instant.now().plusSeconds(600), Instant.now().minusSeconds(5))));
        when(resetTokens.findByTokenHash(UserAuthServiceImpl.hash("old")))
                .thenReturn(Optional.of(token("old", Instant.now().minusSeconds(1), null)));
        when(resetTokens.findByTokenHash(UserAuthServiceImpl.hash("nope"))).thenReturn(Optional.empty());
        String before = ravi.getPasswordHash();

        for (String t : new String[] {"used", "old", "nope"}) {
            assertThatThrownBy(() -> service.resetPassword(t, "BrandNew2026"))
                    .satisfies(e -> assertThat(code(e)).isEqualTo("INVALID_RESET_TOKEN"));
        }
        assertThat(ravi.getPasswordHash()).isEqualTo(before);
    }

    @Test
    void resetNeedsAStrongPassword() {
        when(resetTokens.findByTokenHash(UserAuthServiceImpl.hash("good-token")))
                .thenReturn(Optional.of(token("good-token", Instant.now().plusSeconds(600), null)));
        when(users.findById(1L)).thenReturn(Optional.of(ravi));

        assertThatThrownBy(() -> service.resetPassword("good-token", "weak"))
                .satisfies(e -> assertThat(code(e)).isEqualTo("WEAK_PASSWORD"));
        verify(resetTokens, never()).retireOpenTokens(any(), any());
    }

    private static PasswordResetTokenEntity token(String plain, Instant expires, Instant used) {
        PasswordResetTokenEntity t = new PasswordResetTokenEntity();
        t.setUserId(1L);
        t.setTokenHash(UserAuthServiceImpl.hash(plain));
        t.setExpiresAt(expires);
        t.setUsedAt(used);
        return t;
    }

    // ---------------------------------------------------------------- logout

    @Test
    void logoutEndsTheUsersTokens() {
        Instant before = Instant.now();

        service.logout("Ravi@example.com");

        assertThat(ravi.getTokensValidAfter()).isBetween(before, Instant.now());
    }

    @Test
    void logoutOfAGoneUserIs401() {
        assertThatThrownBy(() -> service.logout("nobody@example.com"))
                .satisfies(e -> assertThat(code(e)).isEqualTo("INVALID_TOKEN"));
    }
}
