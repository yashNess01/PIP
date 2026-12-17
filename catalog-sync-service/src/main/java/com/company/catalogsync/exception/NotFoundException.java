package com.company.catalogsync.exception;

/** The resource does not exist or is outside the caller's partner scope (always 404, no information leak). */
public class NotFoundException extends RuntimeException {
    public NotFoundException(String message) {
        super(message);
    }
}
