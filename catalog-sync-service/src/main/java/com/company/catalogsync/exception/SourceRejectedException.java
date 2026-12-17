package com.company.catalogsync.exception;

/** Permanent source errors (bad credentials, 4xx other than 429): never retried. */
public class SourceRejectedException extends RuntimeException {
    public SourceRejectedException(String message, Throwable cause) {
        super(message, cause);
    }
}
