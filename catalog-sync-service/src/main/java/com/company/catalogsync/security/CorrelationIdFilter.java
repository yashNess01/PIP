package com.company.catalogsync.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;

/**
 * Puts a correlation id (X-Correlation-Id or a new one) into the MDC and the response, and writes one log line when
 * an API request arrives and one when it is answered (status, time, who). If only the first line shows, the request
 * is still running; if neither shows, the request never reached the application.
 */
public class CorrelationIdFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-Correlation-Id";
    private static final Logger log = LoggerFactory.getLogger("HTTP");
    private static final long SLOW_MS = 10_000;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String id = request.getHeader(HEADER);
        if (id == null || id.isBlank() || id.length() > 64 || !id.matches("[A-Za-z0-9._-]+")) {
            id = UUID.randomUUID().toString();
        }
        MDC.put("correlationId", id);
        response.setHeader(HEADER, id);
        boolean logged = request.getRequestURI().startsWith("/api/");
        long start = System.nanoTime();
        if (logged) {
            log.info("--> {} {} [correlationId={}]", request.getMethod(), request.getRequestURI(), id);
        }
        try {
            chain.doFilter(request, response);
        } finally {
            if (logged) {
                long ms = (System.nanoTime() - start) / 1_000_000;
                int status = response.getStatus();
                String line = "<-- {} {} -> {} in {} ms, user={} [correlationId={}]";
                Object[] args = {request.getMethod(), request.getRequestURI(), status, ms, who(), id};
                if (status >= 500 || ms >= SLOW_MS) {
                    log.warn(line, args);
                } else {
                    log.info(line, args);
                }
            }
            MDC.remove("correlationId");
        }
    }

    /** The caller as the security filters saw it, or "-" when not logged in. */
    static String who() {
        Authentication a = SecurityContextHolder.getContext().getAuthentication();
        if (a != null && a.getPrincipal() instanceof CatalogPrincipal p) {
            return p.name() + " (" + p.role() + ")";
        }
        return "-";
    }
}
