package com.company.catalogsync.service;

/** See {@link HousekeepingServiceImpl} for the implementation. */
public interface HousekeepingService {

    /** IN_PROGRESS runs whose heartbeat is older than 10 minutes belonged to a crashed instance: FAILED (ABANDONED). */
    int recoverStaleRuns();

    /** One automatic run-level retry, 30 minutes after a source-unavailable failure. */
    int autoRetrySourceFailures();

    int purgeRejects();

    /** Staging rows of runs older than 7 days, and rejects of dry runs older than 7 days. */
    int purgeStaging();

    int purgeInactiveProducts();

    int purgeRuns();

    int purgeSentOutbox();

    /** Raw archive retention where no S3 lifecycle rule exists (filesystem fallback). */
    int purgeRawFiles();
}
