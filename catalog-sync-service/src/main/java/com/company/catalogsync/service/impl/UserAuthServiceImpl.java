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
import com.company.catalogsync.security.PasswordPolicy;
import com.company.catalogsync.security.TokenFactory;
import com.company.catalogsync.service.UserAuthService;
import com.company.catalogsync.util.RecordHasher;

import lombok.extern.slf4j.Slf4j;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;

/**
 * Email + password login for people (a UI). Gives the same JWT as POST /auth/token, so roles and partner rules are
 * the same as for API keys. Wrong email and wrong password get the same answer, and an unknown email still runs one
 * BCrypt check, so the answer does not tell which emails exist.
 */
@Service
@ConditionalOnProperty(name = "catalog-sync.security.token-issuer.enabled", havingValue = "true")
@Slf4j
public class UserAuthServiceImpl implements UserAuthService {

    private static final Logger audit = LoggerFactory.getLogger("AUDIT");
    private static final SecureRandom RANDOM = new SecureRandom();
    static final String WRONG_LOGIN = "The email or password is wrong";

    private final AppUserRepository users;
    private final PartnerRepository partners;
    private final PasswordResetTokenRepository resetTokens;
    private final PasswordEncoder encoder;
    private final TokenFactory tokens;
    private final PasswordResetMailer mailer;
    private final RateLimiter rateLimiter;
    private final Duration resetTtl;
    private final String dummyHash;

    public UserAuthServiceImpl(AppUserRepository users, PartnerRepository partners, PasswordResetTokenRepository resetTokens,
                               PasswordEncoder encoder, TokenFactory tokens, PasswordResetMailer mailer, RateLimiter rateLimiter,
                               @Value("${catalog-sync.security.users.reset-token-ttl:30m}") Duration resetTtl) {
        this.users = users;
        this.partners = partners;
        this.resetTokens = resetTokens;
        this.encoder = encoder;
        this.tokens = tokens;
        this.mailer = mailer;
        this.rateLimiter = rateLimiter;
        this.resetTtl = resetTtl;
        this.dummyHash = encoder.encode("not-a-real-password-0");
    }

    @Override
    @Transactional
    public TokenResponse login(String email, String password) {
        String e = UserAdminServiceImpl.normalize(email);
        rateLimiter.checkLogin(e);
        AppUserEntity u = checkPassword(e, password);
        if (u.isMustChangePassword()) {
            throw new BusinessException(403, "PASSWORD_CHANGE_REQUIRED",
                    "Choose your own password first: POST /api/v1/auth/first-password",
                    Map.of("next", "/api/v1/auth/first-password"));
        }
        return issue(u);
    }

    @Override
    @Transactional
    public TokenResponse setFirstPassword(String email, String temporaryPassword, String newPassword, String confirmPassword) {
        String e = UserAdminServiceImpl.normalize(email);
        rateLimiter.checkLogin(e);
        AppUserEntity u = checkPassword(e, temporaryPassword);
        if (!u.isMustChangePassword()) {
            throw new BusinessException(409, "PASSWORD_ALREADY_SET", "This user already chose a password; log in with it");
        }
        if (!newPassword.equals(confirmPassword)) {
            throw new BusinessException(400, "PASSWORD_MISMATCH", "newPassword and confirmPassword are not the same");
        }
        PasswordPolicy.check(newPassword, e);
        if (newPassword.equals(temporaryPassword)) {
            throw new BusinessException(400, "WEAK_PASSWORD", "The new password must be different from the temporary one");
        }
        setPassword(u, newPassword);
        audit.info("user {} set their first password", e);
        return issue(u);
    }

    @Override
    @Transactional
    public void forgotPassword(String email) {
        String e = UserAdminServiceImpl.normalize(email);
        rateLimiter.checkPasswordReset(e);
        Optional<AppUserEntity> found = users.findByEmail(e).filter(AppUserEntity::isEnabled);
        if (found.isEmpty()) {
            audit.info("password reset asked for unknown or disabled email {}", e);
            return;
        }
        AppUserEntity u = found.get();
        Instant now = Instant.now();
        resetTokens.retireOpenTokens(u.getId(), now); // only the newest link works
        byte[] raw = new byte[32];
        RANDOM.nextBytes(raw);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
        PasswordResetTokenEntity t = new PasswordResetTokenEntity();
        t.setUserId(u.getId());
        t.setTokenHash(hash(token));
        t.setExpiresAt(now.plus(resetTtl));
        resetTokens.save(t);
        audit.info("password reset link sent to {}, valid until {}", e, t.getExpiresAt());
        String to = u.getEmail();
        String name = u.getName();
        Instant expires = t.getExpiresAt();
        // Sent after the commit (so the link already works) and in the background (so the answer time is the same
        // whether or not the email exists).
        Runnable send = () -> mailer.sendInBackground(to, name, token, expires);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    send.run();
                }
            });
        } else {
            send.run();
        }
    }

    @Override
    @Transactional
    public void resetPassword(String token, String newPassword) {
        Instant now = Instant.now();
        PasswordResetTokenEntity t = resetTokens.findByTokenHash(hash(token.trim()))
                .filter(x -> x.isUsable(now))
                .orElseThrow(() -> new BusinessException(400, "INVALID_RESET_TOKEN",
                        "The reset link is wrong, already used or expired; ask for a new one"));
        AppUserEntity u = users.findById(t.getUserId()).filter(AppUserEntity::isEnabled)
                .orElseThrow(() -> new BusinessException(400, "INVALID_RESET_TOKEN",
                        "The reset link is wrong, already used or expired; ask for a new one"));
        PasswordPolicy.check(newPassword, u.getEmail());
        setPassword(u, newPassword);
        resetTokens.retireOpenTokens(u.getId(), now); // this link and any other open one
        audit.info("user {} reset their password with a reset link", u.getEmail());
    }

    @Override
    @Transactional
    public void logout(String email) {
        AppUserEntity u = users.findByEmail(UserAdminServiceImpl.normalize(email))
                .orElseThrow(() -> new BusinessException(401, "INVALID_TOKEN", "This user no longer exists"));
        // compared in whole seconds (the JWT's iat has no milliseconds), so a new login right after logout still works
        u.setTokensValidAfter(Instant.now());
        audit.info("user {} logged out (all tokens ended)", u.getEmail());
    }

    /** The user with this email and password, or 401/403. Always runs one BCrypt check. */
    private AppUserEntity checkPassword(String email, String password) {
        Optional<AppUserEntity> found = users.findByEmail(email);
        String hashToCheck = found.map(AppUserEntity::getPasswordHash).orElse(dummyHash);
        boolean ok = password != null && encoder.matches(password, hashToCheck);
        if (found.isEmpty() || !ok) {
            audit.info("login failed for {}", email);
            throw new BusinessException(401, "INVALID_CREDENTIALS", WRONG_LOGIN);
        }
        AppUserEntity u = found.get();
        if (!u.isEnabled()) {
            audit.info("login refused for disabled user {}", email);
            throw new BusinessException(403, "USER_DISABLED", "This user is disabled; ask an admin");
        }
        return u;
    }

    private TokenResponse issue(AppUserEntity u) {
        String partnerCode = null;
        if (u.getRole() == Role.PARTNER) {
            partnerCode = u.getPartnerId() == null ? null
                    : partners.findById(u.getPartnerId()).map(PartnerEntity::getCode).orElse(null);
            if (partnerCode == null) {
                throw new BusinessException(403, "USER_DISABLED", "This partner user is not linked to a partner; ask an admin");
            }
        }
        u.setLastLoginAt(Instant.now());
        audit.info("user {} logged in ({})", u.getEmail(), u.getRole());
        return tokens.issue(u.getEmail(), u.getRole(), partnerCode);
    }

    private void setPassword(AppUserEntity u, String newPassword) {
        u.setPasswordHash(encoder.encode(newPassword));
        u.setMustChangePassword(false);
        u.setPasswordChangedAt(Instant.now());
    }

    static String hash(String token) {
        return RecordHasher.sha256Hex(token.getBytes(StandardCharsets.UTF_8));
    }
}
