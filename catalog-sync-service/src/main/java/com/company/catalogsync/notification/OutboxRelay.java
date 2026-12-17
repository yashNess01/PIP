package com.company.catalogsync.notification;

import com.company.catalogsync.entity.NotificationEntity;
import com.company.catalogsync.enums.OutboxStatus;
import com.company.catalogsync.repository.NotificationRepository;

import lombok.extern.slf4j.Slf4j;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * Publishes PENDING outbox events. A failed publish is retried with backoff (1 min doubling to 1 h)
 * for up to 24 hours, then the row is marked FAILED and the health shows DEGRADED.
 */
@Component
@Slf4j
public class OutboxRelay {

    private static final Duration GIVE_UP_AFTER = Duration.ofHours(24);

    private final NotificationRepository outbox;
    private final NotificationPublisher publisher;
    private final TransactionTemplate tx;
    private volatile boolean lastPublishFailed;

    public OutboxRelay(NotificationRepository outbox, NotificationPublisher publisher, TransactionTemplate tx, MeterRegistry metrics) {
        this.outbox = outbox;
        this.publisher = publisher;
        this.tx = tx;
        Gauge.builder("catalog_sync_outbox_pending", () -> outbox.countByStatus(OutboxStatus.PENDING)).register(metrics);
    }

    /** Publishes one batch; returns how many events were sent. */
    public int publishPending() {
        List<NotificationEntity> batch = outbox.findByStatusAndNextAttemptAtLessThanEqualOrderByIdAsc(OutboxStatus.PENDING,
                Instant.now(), PageRequest.of(0, 50));
        int sent = 0;
        for (NotificationEntity e : batch) {
            try {
                publisher.publish(e.getEventType().dbValue(), e.getPayload());
                e.setStatus(OutboxStatus.SENT);
                e.setSentAt(Instant.now());
                e.setLastError(null);
                sent++;
                lastPublishFailed = false;
            } catch (Exception ex) {
                lastPublishFailed = true;
                e.setAttempts(e.getAttempts() + 1);
                e.setLastError(truncate(ex.getMessage()));
                if (e.getCreatedAt() != null && e.getCreatedAt().plus(GIVE_UP_AFTER).isBefore(Instant.now())) {
                    e.setStatus(OutboxStatus.FAILED);
                    log.error("Outbox event {} ({}) given up after {} attempts", e.getId(), e.getEventType(), e.getAttempts());
                } else {
                    e.setNextAttemptAt(Instant.now().plus(backoff(e.getAttempts())));
                    log.warn("Outbox event {} publish failed (attempt {}): {}", e.getId(), e.getAttempts(), ex.getMessage());
                }
            }
            tx.executeWithoutResult(s -> outbox.save(e));
        }
        return sent;
    }

    public boolean isDegraded() {
        return lastPublishFailed || !publisher.isHealthy();
    }

    static Duration backoff(int attempts) {
        long minutes = Math.min(60, 1L << Math.min(attempts - 1, 6));
        return Duration.ofMinutes(minutes);
    }

    private static String truncate(String s) {
        return s == null || s.length() <= 1000 ? s : s.substring(0, 1000);
    }
}
