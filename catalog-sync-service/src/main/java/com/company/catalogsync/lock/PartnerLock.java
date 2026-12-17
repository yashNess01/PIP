package com.company.catalogsync.lock;

import java.util.Optional;

/** One distributed lock per partner, shared by scheduled and on-demand runs (ShedLock on MySQL). */
public interface PartnerLock {

    Optional<RunLock> tryLock(String partnerCode);

    /** Releases a lock left by a crashed instance (stale-run recovery). */
    void forceRelease(String partnerCode, String lockedBy);

    interface RunLock {
        void unlock();
    }
}
