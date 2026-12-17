package com.company.catalogsync.controller;

import com.company.catalogsync.dto.request.TokenRequest;
import com.company.catalogsync.dto.response.TokenResponse;
import com.company.catalogsync.service.AuthTokenService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * POST /api/v1/auth/token: trade an API key for a JWT (built-in issuer, local-fs and aws-dev profiles).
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

    @PostMapping("/token")
    @Operation(summary = "Get a JWT for an API key",
            description = "Send {\"apiKey\": \"local-operator-key\"}. Use the returned access_token as 'Authorization: Bearer ...'.")
    public TokenResponse token(@Valid @RequestBody TokenRequest request) {
        log.debug("token: issuing a token for the supplied API key");
        TokenResponse response = tokens.issue(request.apiKey());
        log.debug("token: issued, role={}, partnerCode={}", response.role(), response.partnerCode());
        return response;
    }
}
