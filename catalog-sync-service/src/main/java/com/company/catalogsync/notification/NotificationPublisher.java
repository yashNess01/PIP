package com.company.catalogsync.notification;

/** Publishes an outbox event (SNS topic on AWS; in-process in the local-fs profile). */
public interface NotificationPublisher {

    void publish(String eventType, String payloadJson) throws Exception;

    /** False when the downstream is known to be unavailable (health shows DEGRADED). */
    default boolean isHealthy() {
        return true;
    }
}
