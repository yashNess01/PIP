package com.company.catalogsync.exception;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.beans.TypeMismatchException;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authorization.AuthorizationDeniedException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import tools.jackson.core.JacksonException;
import tools.jackson.core.exc.StreamReadException;
import tools.jackson.databind.exc.InvalidFormatException;
import tools.jackson.databind.exc.MismatchedInputException;
import tools.jackson.databind.exc.UnrecognizedPropertyException;

import java.net.URI;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Every error as RFC 9457 Problem Details with a stable code and the correlation id.
 *
 * <p>Extends Spring's {@link ResponseEntityExceptionHandler}, so the framework's own errors (invalid body, unreadable
 * JSON, wrong parameter type, missing parameter, unsupported method or media type, ...) come through here as well,
 * and Spring Boot's generic problem handler (which only says "Invalid request content.") stays out of the way.
 * A request error names each wrong field with the value sent and a readable message, and is logged at WARN with
 * the method, path, details and correlation id; server errors are logged at ERROR with the stack trace.
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
@Slf4j
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Pattern SECRET_FIELD = Pattern.compile("(?i).*(api.?key|password|secret|token).*");
    private static final int MAX_VALUE_CHARS = 100;

    // ------------------------------------------------------------------ our own exceptions

    @ExceptionHandler(RunInProgressException.class)
    ResponseEntity<ProblemDetail> runInProgress(RunInProgressException e, HttpServletRequest req) {
        return problem(409, "RUN_IN_PROGRESS", "Run already in progress", e.getMessage(), req,
                e.activeRunId() == null ? Map.of() : Map.of("activeRunId", e.activeRunId()));
    }

    /** Two decisions raced (for example approve and discard on the same quarantined run): the second one loses. */
    @ExceptionHandler(IllegalRunTransitionException.class)
    ResponseEntity<ProblemDetail> illegalTransition(IllegalRunTransitionException e, HttpServletRequest req) {
        return problem(409, "RUN_STATE_CHANGED", "Run state changed", e.getMessage(), req, Map.of());
    }

    @ExceptionHandler(NotFoundException.class)
    ResponseEntity<ProblemDetail> notFound(NotFoundException e, HttpServletRequest req) {
        return problem(404, "NOT_FOUND", "Not found", e.getMessage(), req, Map.of());
    }

    @ExceptionHandler(BusinessException.class)
    ResponseEntity<ProblemDetail> business(BusinessException e, HttpServletRequest req) {
        ResponseEntity<ProblemDetail> resp = problem(e.status(), e.code(), title(e.code()), e.getMessage(), req, e.properties());
        Object retryAfter = e.properties().get("retryAfterSeconds");
        if (retryAfter != null) {
            return ResponseEntity.status(e.status()).header(HttpHeaders.RETRY_AFTER, retryAfter.toString()).body(resp.getBody());
        }
        return resp;
    }

    /** Bean validation on query/path parameters of a @Validated bean (outside Spring MVC's own method validation). */
    @ExceptionHandler(ConstraintViolationException.class)
    ResponseEntity<ProblemDetail> constraintViolation(ConstraintViolationException e, HttpServletRequest req) {
        List<Map<String, Object>> errors = e.getConstraintViolations().stream()
                .map(v -> fieldError(lastNode(v.getPropertyPath().toString()), v.getInvalidValue(), v.getMessage()))
                .toList();
        return validation(errors, req);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<ProblemDetail> illegalArgument(IllegalArgumentException e, HttpServletRequest req) {
        return problem(400, "BAD_REQUEST", "Invalid request", e.getMessage(), req, Map.of());
    }

    @ExceptionHandler({AccessDeniedException.class, AuthorizationDeniedException.class})
    ResponseEntity<ProblemDetail> denied(Exception e, HttpServletRequest req) {
        return problem(403, "FORBIDDEN", "Forbidden", "Your role does not allow this operation", req, Map.of());
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ProblemDetail> unexpected(Exception e, HttpServletRequest req) {
        log.error("Unhandled error on {} {} [correlationId={}]", req.getMethod(), req.getRequestURI(), MDC.get("correlationId"), e);
        return problem(500, "INTERNAL_ERROR", "Internal error", "Unexpected error; quote the correlation id to support", req, Map.of());
    }

    // ------------------------------------------------------------------ Spring MVC's own exceptions

    /** @Valid on a request body: every wrong field with the value sent and why. */
    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException e, HttpHeaders headers,
                                                                  HttpStatusCode status, WebRequest request) {
        List<Map<String, Object>> errors = new ArrayList<>();
        for (FieldError f : e.getBindingResult().getFieldErrors()) {
            errors.add(fieldError(f.getField(), f.getRejectedValue(), f.getDefaultMessage()));
        }
        e.getBindingResult().getGlobalErrors().forEach(g -> errors.add(fieldError(g.getObjectName(), null, g.getDefaultMessage())));
        return widen(validation(errors, req(request)));
    }

    /** Constraints directly on controller method parameters (Spring 6.1+ method validation). */
    @Override
    protected ResponseEntity<Object> handleHandlerMethodValidationException(HandlerMethodValidationException e, HttpHeaders headers,
                                                                            HttpStatusCode status, WebRequest request) {
        List<Map<String, Object>> errors = new ArrayList<>();
        e.getParameterValidationResults().forEach(r -> {
            String name = r.getMethodParameter().getParameterName();
            for (MessageSourceResolvable error : r.getResolvableErrors()) {
                String field = error instanceof FieldError f ? f.getField() : name;
                Object value = error instanceof FieldError f ? f.getRejectedValue() : r.getArgument();
                errors.add(fieldError(field, value, error.getDefaultMessage()));
            }
        });
        return widen(validation(errors, req(request)));
    }

    /** The body is not valid JSON, or a field has the wrong type or an unknown enum value. */
    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(HttpMessageNotReadableException e, HttpHeaders headers,
                                                                  HttpStatusCode status, WebRequest request) {
        HttpServletRequest req = req(request);
        JacksonException jackson = find(e, JacksonException.class);
        if (jackson instanceof InvalidFormatException ife) {
            return widen(validation(List.of(fieldError(path(ife), ife.getValue(), expected(ife.getTargetType()))), req));
        }
        if (jackson instanceof UnrecognizedPropertyException upe) {
            return widen(validation(List.of(fieldError(path(upe), null, "is not a field of this request")), req));
        }
        if (jackson instanceof MismatchedInputException mie && !path(mie).isEmpty()) {
            return widen(validation(List.of(fieldError(path(mie), null, "has the wrong type: " + expected(mie.getTargetType()))), req));
        }
        if (jackson instanceof StreamReadException sre) {
            String where = sre.getLocation() == null ? ""
                    : " at line " + sre.getLocation().getLineNr() + ", column " + sre.getLocation().getColumnNr();
            return widen(problem(400, "MALFORMED_JSON", "Malformed JSON",
                    "The request body is not valid JSON" + where + ": " + sre.getOriginalMessage(), req, Map.of()));
        }
        String detail = e.getMessage() != null && e.getMessage().startsWith("Required request body is missing")
                ? "The request body is missing; send a JSON object" : "The request body could not be read: " + rootMessage(e);
        return widen(problem(400, "MALFORMED_JSON", "Malformed JSON", detail, req, Map.of()));
    }

    /** A query or path parameter of the wrong type, for example ?resolution=OPENED or a non-numeric page. */
    @Override
    protected ResponseEntity<Object> handleTypeMismatch(TypeMismatchException e, HttpHeaders headers, HttpStatusCode status,
                                                        WebRequest request) {
        String name = e.getPropertyName() != null ? e.getPropertyName() : "parameter";
        return widen(validation(List.of(fieldError(name, e.getValue(), expected(e.getRequiredType()))), req(request)));
    }

    @Override
    protected ResponseEntity<Object> handleMissingServletRequestParameter(MissingServletRequestParameterException e, HttpHeaders headers,
                                                                          HttpStatusCode status, WebRequest request) {
        return widen(validation(List.of(fieldError(e.getParameterName(), null,
                "is required (query parameter of type " + e.getParameterType() + ")")), req(request)));
    }

    @Override
    protected ResponseEntity<Object> handleMissingServletRequestPart(MissingServletRequestPartException e, HttpHeaders headers,
                                                                     HttpStatusCode status, WebRequest request) {
        return widen(validation(List.of(fieldError(e.getRequestPartName(), null,
                "is required (multipart form field)")), req(request)));
    }

    @Override
    protected ResponseEntity<Object> handleMaxUploadSizeExceededException(MaxUploadSizeExceededException e, HttpHeaders headers,
                                                                          HttpStatusCode status, WebRequest request) {
        // The limit is spring.servlet.multipart.max-file-size; Spring passes it on, so the message never goes out of date.
        long max = e.getMaxUploadSize();
        String limit = max > 0 ? " up to " + max / (1024 * 1024) + " MB" : "";
        return widen(problem(400, "FILE_TOO_LARGE", "File too large", "Only .csv files" + limit + " are accepted (F-SIZE)", req(request), Map.of()));
    }

    /** Every other framework error (method not allowed, unsupported media type, ...): our format, code and log line. */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception e, Object body, HttpHeaders headers, HttpStatusCode status,
                                                             WebRequest request) {
        HttpServletRequest req = req(request);
        String detail = body instanceof ProblemDetail p && p.getDetail() != null ? p.getDetail() : e.getMessage();
        if (status.is5xxServerError()) {
            log.error("Error on {} {} [correlationId={}]", req.getMethod(), req.getRequestURI(), MDC.get("correlationId"), e);
        }
        HttpStatus known = HttpStatus.resolve(status.value());
        String code = known == null ? "HTTP_" + status.value() : known.name();
        ResponseEntity<ProblemDetail> resp = problem(status.value(), code, known == null ? "Error" : known.getReasonPhrase(),
                detail, req, Map.of());
        return ResponseEntity.status(status).headers(headers).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(resp.getBody());
    }

    // ------------------------------------------------------------------ building the answer

    /** 400 VALIDATION_FAILED: detail names every field ("clientId: must be ... (sent \"X\")"), errors lists them. */
    static ResponseEntity<ProblemDetail> validation(List<Map<String, Object>> errors, HttpServletRequest req) {
        String detail = errors.isEmpty() ? "The request is invalid" : errors.stream().map(m -> {
            String s = m.get("field") + ": " + m.get("message");
            return m.containsKey("rejectedValue") ? s + " (sent " + quote(m.get("rejectedValue")) + ")" : s;
        }).collect(Collectors.joining("; "));
        return problem(400, "VALIDATION_FAILED", "Invalid request", detail, req, Map.of("errors", errors));
    }

    static Map<String, Object> fieldError(String field, Object value, String message) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("field", field == null || field.isBlank() ? "body" : field);
        if (value != null) {
            m.put("rejectedValue", SECRET_FIELD.matcher(String.valueOf(field)).matches() ? "***" : shorten(String.valueOf(value)));
        }
        m.put("message", message == null ? "is invalid" : message);
        return m;
    }

    static ResponseEntity<ProblemDetail> problem(int status, String code, String title, String detail,
                                                 HttpServletRequest req, Map<String, ?> extra) {
        ProblemDetail p = ProblemDetail.forStatusAndDetail(HttpStatusCode.valueOf(status), detail);
        p.setTitle(title);
        p.setType(URI.create("https://catalog-sync/errors/" + code.toLowerCase(Locale.ROOT).replace('_', '-')));
        p.setInstance(URI.create(req.getRequestURI()));
        p.setProperty("code", code);
        p.setProperty("correlationId", MDC.get("correlationId"));
        extra.forEach(p::setProperty);
        if (status >= 400 && status < 500) {
            log.warn("Request rejected: {} {} -> {} {}: {} [correlationId={}]", req.getMethod(), req.getRequestURI(), status, code,
                    detail, MDC.get("correlationId"));
        }
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(p);
    }

    /** What a value of this type must look like, in words; enums list their values. */
    static String expected(Class<?> type) {
        if (type == null) {
            return "has an invalid value";
        }
        if (type.isEnum()) {
            return "must be one of " + Arrays.stream(type.getEnumConstants()).map(String::valueOf).collect(Collectors.joining(", "));
        }
        String name = type.getSimpleName();
        return switch (name) {
            case "Integer", "int", "Long", "long", "Short", "short" -> "must be a whole number";
            case "BigDecimal", "Double", "double", "Float", "float" -> "must be a number, for example 25 or 12.5";
            case "Boolean", "boolean" -> "must be true or false";
            case "Instant", "OffsetDateTime", "ZonedDateTime" -> "must be an ISO-8601 timestamp, for example 2026-12-31T18:30:00Z";
            case "LocalDate" -> "must be a date yyyy-MM-dd";
            case "UUID" -> "must be a UUID";
            case "List", "Set", "Collection" -> "must be a JSON array";
            case "String" -> "must be a text value";
            default -> "must be of type " + name;
        };
    }

    private static String path(JacksonException e) {
        StringBuilder sb = new StringBuilder();
        for (JacksonException.Reference r : e.getPath()) {
            if (r.getPropertyName() != null) {
                if (!sb.isEmpty()) {
                    sb.append('.');
                }
                sb.append(r.getPropertyName());
            } else if (r.getIndex() >= 0) {
                sb.append('[').append(r.getIndex()).append(']');
            }
        }
        return sb.toString();
    }

    private static String lastNode(String propertyPath) {
        int dot = propertyPath.lastIndexOf('.');
        return dot < 0 ? propertyPath : propertyPath.substring(dot + 1);
    }

    private static <T extends Throwable> T find(Throwable t, Class<T> type) {
        for (Throwable c = t; c != null; c = c.getCause() == c ? null : c.getCause()) {
            if (type.isInstance(c)) {
                return type.cast(c);
            }
        }
        return null;
    }

    private static String rootMessage(Throwable t) {
        Throwable c = t;
        while (c.getCause() != null && c.getCause() != c) {
            c = c.getCause();
        }
        return String.valueOf(c.getMessage());
    }

    private static String shorten(String v) {
        return v.length() > MAX_VALUE_CHARS ? v.substring(0, MAX_VALUE_CHARS) + "..." : v;
    }

    private static String quote(Object v) {
        return "\"" + v + "\"";
    }

    private static HttpServletRequest req(WebRequest request) {
        return ((ServletWebRequest) request).getRequest();
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static ResponseEntity<Object> widen(ResponseEntity<ProblemDetail> r) {
        return (ResponseEntity) r;
    }

    private static String title(String code) {
        String t = code.replace('_', ' ').toLowerCase(Locale.ROOT);
        return Character.toUpperCase(t.charAt(0)) + t.substring(1);
    }
}
