package com.company.catalogsync.exception;

/** A run for the partner already holds the lock (HTTP 409 RUN_IN_PROGRESS). */
public class RunInProgressException extends RuntimeException {

    private final String activeRunId;

    public RunInProgressException(String partnerCode, String activeRunId) {
        super("Partner " + partnerCode + " has an active run");
        this.activeRunId = activeRunId;
    }

    public String activeRunId() {
        return activeRunId;
    }
}
