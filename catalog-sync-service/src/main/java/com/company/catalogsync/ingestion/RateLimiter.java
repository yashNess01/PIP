package com.company.catalogsync.ingestion;

import com.company.catalogsync.config.CatalogSyncProperties;
import com.company.catalogsync.exception.BusinessException;

import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.ConsumptionProbe;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Bucket4j rate limits (configurable): 60 requests per minute per client on upload, resubmit and manual
 * trigger; 20 dry runs per partner per hour. Excess calls get 429 with Retry-After.
 * Buckets are per instance; with N instances behind the load balancer the effective limit is up to N times
 * higher (AWS WAF adds a coarse shared limit in front).
 */
@Component
public class RateLimiter {

    private final Map<String, Bucket> buckets = new ConcurrentHashMap<>();
    private final CatalogSyncProperties.RateLimits limits;

    public RateLimiter(CatalogSyncProperties props) {
        this.limits = props.rateLimits();
    }

    public void checkClient(String clientId) {
        consume("client:" + clientId, limits.perClientPerMinute(), Duration.ofMinutes(1));
    }

    public void checkDryRun(String partnerCode) {
        consume("dryrun:" + partnerCode, limits.dryRunsPerPartnerPerHour(), Duration.ofHours(1));
    }

    /** Login and first-password tries: 10 per minute per email, so passwords can't be guessed quickly. */
    public void checkLogin(String email) {
        consume("login:" + email, LOGINS_PER_MINUTE, Duration.ofMinutes(1));
    }

    /** Forgot-password emails: 5 per hour per email, so nobody can flood an inbox. */
    public void checkPasswordReset(String email) {
        consume("reset:" + email, RESETS_PER_HOUR, Duration.ofHours(1));
    }

    static final int LOGINS_PER_MINUTE = 10;
    static final int RESETS_PER_HOUR = 5;

    private void consume(String key, int capacity, Duration period) {
        if (capacity <= 0) {
            return;
        }
        Bucket bucket = buckets.computeIfAbsent(key, k -> Bucket.builder()
                .addLimit(Bandwidth.builder().capacity(capacity).refillGreedy(capacity, period).build())
                .build());
        ConsumptionProbe probe = bucket.tryConsumeAndReturnRemaining(1);
        if (!probe.isConsumed()) {
            long seconds = Math.max(1, Duration.ofNanos(probe.getNanosToWaitForRefill()).toSeconds());
            throw new BusinessException(429, "RATE_LIMITED", "Too many requests; retry in " + seconds + " s",
                    Map.of("retryAfterSeconds", seconds));
        }
    }
}
