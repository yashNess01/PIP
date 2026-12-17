package com.company.catalogsync.exception;

/** The input is not valid UTF-8. */
public class EncodingException extends RuntimeException {
    public EncodingException(String message, Throwable cause) {
        super(message, cause);
    }
}
