package com.company.catalogsync.controller;

import com.company.catalogsync.dto.request.FirstPasswordRequest;
import com.company.catalogsync.dto.request.ForgotPasswordRequest;
import com.company.catalogsync.dto.request.LoginRequest;
import com.company.catalogsync.dto.request.ResetPasswordRequest;
import com.company.catalogsync.dto.request.TokenRequest;
import com.company.catalogsync.dto.response.AuthMessage;
import com.company.catalogsync.dto.response.FirstPasswordResponse;
import com.company.catalogsync.exception.BusinessException;
import com.company.catalogsync.security.CatalogPrincipal;
import com.company.catalogsync.security.CurrentUser;
import com.company.catalogsync.dto.response.TokenResponse;
import com.company.catalogsync.service.AuthTokenService;
import com.company.catalogsync.service.UserAuthService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * POST /api/v1/auth/token: trade an API key for a JWT (scripts and partner systems).
 * POST /api/v1/auth/login and the password endpoints: people with email + password (a UI). Both give the same JWT.
 * Built-in issuer only (local-fs and aws-dev profiles).
 * On AWS, Cognito issues the tokens instead; this endpoint is then absent (404).
 */
@RestController
@RequestMapping(ApiPaths.V1 + "/auth")
@RequiredArgsConstructor
@Tag(name = "Auth")
@ConditionalOnProperty(name = "catalog-sync.security.token-issuer.enabled", havingValue = "true")
@Slf4j
public class AuthController {

    private final AuthTokenService tokens;
    private final UserAuthService users;

    @PostMapping("/token")
    @Operation(summary = "Get a JWT for an API key",
            description = "Send {\"apiKey\": \"local-operator-key\"}. Use the returned access_token as 'Authorization: Bearer ...'.")
    public TokenResponse token(@Valid @RequestBody TokenRequest request) {
        log.debug("token: issuing a token for the supplied API key");
        TokenResponse response = tokens.issue(request.apiKey());
        log.debug("token: issued, role={}, partnerCode={}", response.role(), response.partnerCode());
        return response;
    }

    @PostMapping("/login")
    @Operation(summary = "Log in with email and password",
            description = "Gives the same JWT as /auth/token. 401 INVALID_CREDENTIALS (wrong email or password, same answer for both), "
                    + "403 PASSWORD_CHANGE_REQUIRED (temporary password: use /auth/first-password), 403 USER_DISABLED, 429 after 10 tries a minute.")
    public TokenResponse login(@Valid @RequestBody LoginRequest request) {
        return users.login(request.email(), request.password());
    }

    @PostMapping("/first-password")
    @Operation(summary = "Replace the temporary password from the admin, and log in",
            description = "Answers \"Password changed successfully\" with a JWT. 400 PASSWORD_MISMATCH (confirmPassword differs), "
                    + "400 WEAK_PASSWORD (10-64 characters, a letter and a digit, not your email), 409 PASSWORD_ALREADY_SET.")
    public FirstPasswordResponse firstPassword(@Valid @RequestBody FirstPasswordRequest request) {
        return FirstPasswordResponse.of(users.setFirstPassword(request.email(), request.temporaryPassword(),
                request.newPassword(), request.confirmPassword()));
    }

    @PostMapping("/forgot-password")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @Operation(summary = "Email a reset link (valid 30 minutes, one use)",
            description = "Always 202, also for an unknown email, so the answer does not tell who has an account. 5 per hour per email.")
    public AuthMessage forgotPassword(@Valid @RequestBody ForgotPasswordRequest request) {
        users.forgotPassword(request.email());
        return new AuthMessage("If this email has an account, a reset link was sent to it");
    }

    @PostMapping("/reset-password")
    @Operation(summary = "Choose a new password with the token from the reset email",
            description = "400 INVALID_RESET_TOKEN (wrong, used or expired), 400 WEAK_PASSWORD. Then log in with /auth/login.")
    public AuthMessage resetPassword(@Valid @RequestBody ResetPasswordRequest request) {
        users.resetPassword(request.token(), request.newPassword());
        return new AuthMessage("Password changed; log in with the new password");
    }

    @PostMapping("/logout")
    @Operation(summary = "Log out: end every token of the logged-in email user",
            description = "Send the Bearer token from /auth/login. All tokens of this user stop working (every device); log in again for a new one. "
                    + "400 LOGOUT_NOT_SUPPORTED for API-key logins: their tokens end after 60 minutes, or revoke the key.")
    public AuthMessage logout() {
        CatalogPrincipal me = CurrentUser.principal();
        if (!"password".equals(me.authType())) {
            log.warn("logout refused for {}: not an email login ({})", me.name(), me.authType());
            throw new BusinessException(400, "LOGOUT_NOT_SUPPORTED",
                    "Logout is for email + password logins; API-key tokens end after 60 minutes, or revoke the key");
        }
        users.logout(me.name());
        log.info("logout: {} logged out", me.name());
        return new AuthMessage("Logged out successfully");
    }
}
