package com.company.catalogsync.service;

import com.company.catalogsync.model.RunContext;
import com.company.catalogsync.model.RunOpenRequest;

import java.util.Optional;

/** See {@link RunServiceImpl} for the implementation. */
public interface RunService {

    /**
     * Takes the partner lock (not for dry runs) and inserts the IN_PROGRESS row.
     *
     * @throws RunInProgressException when another run of the partner holds the lock
     */
    RunContext open(RunOpenRequest req);

    Optional<String> activeRunId(Long partnerId);

    void heartbeat(RunContext ctx);

    /** Records the run's input details once known (API downloads, retries). */
    void recordInput(RunContext ctx);

    /**
     * Writes the decided outcome with counts and outbox events in one transaction, then releases the
     * lock and runs completion callbacks. Safe to call once per run.
     */
    RunContext finish(RunContext ctx);

    /** Marks the run FAILED (used by the error channel and crash recovery). */
    RunContext fail(RunContext ctx, String code, String message);
}
