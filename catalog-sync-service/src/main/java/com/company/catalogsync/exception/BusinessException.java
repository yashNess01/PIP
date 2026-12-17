package com.company.catalogsync.exception;

import java.util.Map;

/** A request that cannot be served, with a stable error code and the HTTP status to return. */
public class BusinessException extends RuntimeException {

    private final String code;
    private final int status;
    private final Map<String, Object> properties;

    public BusinessException(int status, String code, String message) {
        this(status, code, message, Map.of());
    }

    public BusinessException(int status, String code, String message, Map<String, Object> properties) {
        super(message);
        this.status = status;
        this.code = code;
        this.properties = Map.copyOf(properties);
    }

    public String code() {
        return code;
    }

    public int status() {
        return status;
    }

    public Map<String, Object> properties() {
        return properties;
    }
}
