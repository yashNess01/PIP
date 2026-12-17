package com.company.catalogsync.security;

import com.company.catalogsync.entity.ApiClientEntity;
import com.company.catalogsync.enums.Role;
import com.company.catalogsync.repository.ApiClientRepository;
import com.company.catalogsync.util.RecordHasher;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/**
 * Machine clients: {@code X-API-Key} header. The key is hashed with SHA-256 and looked up in api_client;
 * only hashes are stored. Disabled, revoked or expired clients get 401.
 */
@RequiredArgsConstructor
@Slf4j
public class ApiKeyAuthenticationFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-API-Key";

    private final ApiClientRepository clients;
    private final TransactionTemplate tx;
    private final ProblemWriter problems;

    /** The local partner API stub checks its own (partner) key; it is not a catalog-sync client key. */
    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return request.getRequestURI().startsWith(request.getContextPath() + "/stub/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String key = request.getHeader(HEADER);
        if (key == null || key.isBlank()) {
            chain.doFilter(request, response);
            return;
        }
        String hash = RecordHasher.sha256Hex(key.trim().getBytes(StandardCharsets.UTF_8));
        Optional<ApiClientEntity> client = clients.findByAnyKeyHash(hash);
        Instant now = Instant.now();
        if (client.isPresent() && client.get().isExpiredPreviousKey(hash, now)) {
            log.warn("API key refused: previous key of client {} was rotated out and expired at {}", client.get().getClientId(),
                    client.get().getSecondaryKeyExpiresAt());
            problems.write(request, response, 401, "INVALID_API_KEY", "Invalid API key",
                    "This key was replaced by a key rotation and its grace period has ended; use the new key");
            return;
        }
        if (client.isEmpty() || !client.get().acceptsKeyHash(hash, now) || !client.get().isEnabled() || client.get().getRevokedAt() != null
                || (client.get().getExpiresAt() != null && client.get().getExpiresAt().isBefore(now))
                || (client.get().getRole() == Role.PARTNER && client.get().getPartnerId() == null)) {
            problems.write(request, response, 401, "INVALID_API_KEY", "Invalid API key", "The API key is unknown, disabled or expired");
            return;
        }
        ApiClientEntity c = client.get();
        if (c.getLastUsedAt() == null || c.getLastUsedAt().isBefore(now.minus(Duration.ofMinutes(1)))) {
            tx.executeWithoutResult(s -> clients.touch(c.getId(), now));
        }
        SecurityContextHolder.getContext().setAuthentication(new CatalogAuthentication(
                new CatalogPrincipal(c.getClientId(), c.getRole(), c.getPartnerId(), "api-key")));
        chain.doFilter(request, response);
    }
}
