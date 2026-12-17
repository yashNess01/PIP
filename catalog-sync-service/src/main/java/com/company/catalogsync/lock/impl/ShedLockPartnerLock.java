package com.company.catalogsync.lock.impl;

import com.company.catalogsync.lock.PartnerLock;

import net.javacrumbs.shedlock.core.LockConfiguration;
import net.javacrumbs.shedlock.core.LockProvider;
import net.javacrumbs.shedlock.core.SimpleLock;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/**
 * One ShedLock lock per partner, named catalog-sync:{partnerCode}. lockAtMostFor bounds a lock left by a
 * crashed instance; the keep-alive provider extends it while the run is alive.
 */
public class ShedLockPartnerLock implements PartnerLock {

    public static final String PREFIX = "catalog-sync:";

    private final LockProvider provider;
    private final JdbcTemplate jdbc;
    private final Duration atMostFor;

    public ShedLockPartnerLock(LockProvider keepAliveProvider, JdbcTemplate jdbc, Duration atMostFor) {
        this.provider = keepAliveProvider;
        this.jdbc = jdbc;
        this.atMostFor = atMostFor;
    }

    @Override
    public Optional<RunLock> tryLock(String partnerCode) {
        Optional<SimpleLock> lock = provider.lock(new LockConfiguration(Instant.now(), PREFIX + partnerCode, atMostFor, Duration.ZERO));
        return lock.map(l -> l::unlock);
    }

    @Override
    public void forceRelease(String partnerCode, String lockedBy) {
        jdbc.update("UPDATE shedlock SET lock_until = UTC_TIMESTAMP(3) WHERE name = ? AND locked_by = ? AND lock_until > UTC_TIMESTAMP(3)",
                PREFIX + partnerCode, lockedBy);
    }
}
