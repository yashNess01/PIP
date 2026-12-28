package com.company.catalogsync.security;

import com.company.catalogsync.repository.ApiClientRepository;
import com.company.catalogsync.repository.AppUserRepository;
import com.company.catalogsync.repository.PartnerRepository;

import jakarta.servlet.DispatcherType;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.access.hierarchicalroles.RoleHierarchy;
import org.springframework.security.access.hierarchicalroles.RoleHierarchyImpl;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Stateless API security: JWT bearer tokens for people, X-API-Key for machines. Roles: ADMIN includes
 * OPERATOR, which includes VIEWER; PARTNER is separate and always scoped to its own partner.
 * Per-endpoint roles are declared with @PreAuthorize on the controllers.
 */
@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    @Bean
    public SecurityFilterChain api(HttpSecurity http, ApiClientRepository clients, PartnerRepository partners, AppUserRepository users,
                                   TransactionTemplate tx, ProblemWriter problems, ObjectProvider<JwtDecoder> jwtDecoder,
                                   @Value("${catalog-sync.security.public-docs:true}") boolean publicDocs) throws Exception {
        http.csrf(c -> c.disable())
                .cors(c -> c.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .headers(h -> h.referrerPolicy(r -> r.policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.NO_REFERRER)))
                .authorizeHttpRequests(a -> {
                    // async (streamed CSV exports) and error dispatches continue a request that was already authorised
                    a.dispatcherTypeMatchers(DispatcherType.ASYNC, DispatcherType.ERROR).permitAll();
                    a.requestMatchers("/actuator/health/**", "/actuator/health", "/actuator/info").permitAll();
                    if (publicDocs) {
                        a.requestMatchers("/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs/**").permitAll();
                    } else {
                        a.requestMatchers("/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs/**").hasRole("ADMIN");
                    }
                    a.requestMatchers("/actuator/**").hasRole("ADMIN");
                    a.requestMatchers("/error").permitAll();
                    // built-in token issuer (only mapped when catalog-sync.security.token-issuer.enabled=true)
                    a.requestMatchers(HttpMethod.POST, "/api/v1/auth/token").permitAll();
                    // email + password login for people (same issuer); each checks the password or reset token itself
                    a.requestMatchers(HttpMethod.POST, "/api/v1/auth/login", "/api/v1/auth/first-password",
                            "/api/v1/auth/forgot-password", "/api/v1/auth/reset-password").permitAll();
                    // local partner API stub (only mapped when catalog-sync.partner-api-stub.enabled=true); checks its own key
                    a.requestMatchers(HttpMethod.GET, "/stub/partners/**").permitAll();
                    a.anyRequest().authenticated();
                })
                .exceptionHandling(e -> e
                        .authenticationEntryPoint((req, res, ex) -> problems.write(req, res, 401, "UNAUTHENTICATED",
                                "Authentication required", "Send a Bearer token or an X-API-Key header"))
                        .accessDeniedHandler((req, res, ex) -> problems.write(req, res, 403, "FORBIDDEN",
                                "Forbidden", "Your role does not allow this operation")))
                .addFilterBefore(new CorrelationIdFilter(), BearerTokenAuthenticationFilter.class)
                .addFilterBefore(new ApiKeyAuthenticationFilter(clients, tx, problems), BearerTokenAuthenticationFilter.class);
        if (jwtDecoder.getIfAvailable() != null) {
            http.oauth2ResourceServer(o -> o
                    .jwt(j -> j.jwtAuthenticationConverter(new JwtPrincipalConverter(partners, users)))
                    .authenticationEntryPoint((req, res, ex) -> problems.write(req, res, 401, "INVALID_TOKEN",
                            "Invalid token", ex.getMessage())));
        }
        return http.build();
    }

    /** BCrypt (cost 10) for the passwords of login users; API keys keep their SHA-256 hash. */
    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public static RoleHierarchy roleHierarchy() {
        return RoleHierarchyImpl.fromHierarchy("""
                ROLE_ADMIN > ROLE_OPERATOR
                ROLE_OPERATOR > ROLE_VIEWER
                """);
    }
}
