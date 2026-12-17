package com.company.catalogsync.exception;

/** Source failures that may succeed later (timeouts, 429, 5xx) after retries are exhausted. */
public class SourceUnavailableException extends RuntimeException {
    public SourceUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
