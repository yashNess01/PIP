package com.company.catalogsync.exception;

import com.company.catalogsync.enums.RunStatus;

public class IllegalRunTransitionException extends IllegalStateException {
    public IllegalRunTransitionException(RunStatus from, RunStatus to) {
        super("Run cannot move from " + from + " to " + to);
    }
}
