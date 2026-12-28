package com.company.catalogsync.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;

/** Writes RFC 9457 problem responses from filters (before Spring MVC is involved). */
@Component
@RequiredArgsConstructor
@Slf4j
public class ProblemWriter {

    private final JsonMapper json;

    public void write(HttpServletRequest request, HttpServletResponse response, int status, String code, String title,
                      String detail) throws IOException {
        // 401/403 from the security filters never reach GlobalExceptionHandler, so they are logged here
        log.warn("Request rejected: {} {} -> {} {}: {}, user={} [correlationId={}]", request.getMethod(), request.getRequestURI(),
                status, code, detail, CorrelationIdFilter.who(), MDC.get("correlationId"));
        ProblemDetail p = ProblemDetail.forStatusAndDetail(org.springframework.http.HttpStatusCode.valueOf(status), detail);
        p.setTitle(title);
        p.setType(URI.create("https://catalog-sync/errors/" + code.toLowerCase().replace('_', '-')));
        p.setInstance(URI.create(request.getRequestURI()));
        p.setProperty("code", code);
        p.setProperty("correlationId", MDC.get("correlationId"));
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.getWriter().write(json.writeValueAsString(p));
    }
}
