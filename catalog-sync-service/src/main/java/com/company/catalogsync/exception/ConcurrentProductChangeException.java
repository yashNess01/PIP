package com.company.catalogsync.exception;

/** An optimistic version check failed; the chunk transaction is retried. */
public class ConcurrentProductChangeException extends RuntimeException {
    public ConcurrentProductChangeException(String message) {
        super(message);
    }
}
