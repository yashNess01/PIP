package com.company.catalogsync.enums;

import com.company.catalogsync.exception.IllegalRunTransitionException;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * Run state machine. Illegal transitions throw {@link IllegalRunTransitionException}.
 * Stored values: see V2__enum_check_constraints.sql.
 */
public enum RunStatus implements DbEnum {
    IN_PROGRESS("IN_PROGRESS"),
    SUCCEEDED("SUCCEEDED"),
    COMPLETED_WITH_REJECTS("COMPLETED_WITH_REJECTS"),
    QUARANTINED("QUARANTINED"),
    DISCARDED("DISCARDED"),
    REJECTED_FILE("REJECTED_FILE"),
    SKIPPED_DUPLICATE("SKIPPED_DUPLICATE"),
    VALIDATED("VALIDATED"),
    FAILED("FAILED");

    private static final Map<RunStatus, Set<RunStatus>> ALLOWED = Map.of(
            IN_PROGRESS, EnumSet.of(SUCCEEDED, COMPLETED_WITH_REJECTS, QUARANTINED, REJECTED_FILE,
                    SKIPPED_DUPLICATE, VALIDATED, FAILED),
            QUARANTINED, EnumSet.of(SUCCEEDED, COMPLETED_WITH_REJECTS, DISCARDED));

    private final String dbValue;

    RunStatus(String dbValue) {
        this.dbValue = dbValue;
    }

    @Override
    public String dbValue() {
        return dbValue;
    }

    public static RunStatus fromDb(String value) {
        return DbEnum.fromDb(RunStatus.class, value);
    }

    public boolean canMoveTo(RunStatus target) {
        return ALLOWED.getOrDefault(this, Set.of()).contains(target);
    }

    /** Returns the target status, or throws if the move is not allowed. */
    public RunStatus moveTo(RunStatus target) {
        if (!canMoveTo(target)) {
            throw new IllegalRunTransitionException(this, target);
        }
        return target;
    }

    public boolean isFinal() {
        return this != IN_PROGRESS && this != QUARANTINED;
    }

    /** True when products were written by this run. */
    public boolean isLoaded() {
        return this == SUCCEEDED || this == COMPLETED_WITH_REJECTS;
    }

    /** Outcomes after which the file hash is remembered for duplicate detection. */
    public boolean recordsFileHash() {
        return this == SUCCEEDED || this == COMPLETED_WITH_REJECTS || this == QUARANTINED;
    }

}
