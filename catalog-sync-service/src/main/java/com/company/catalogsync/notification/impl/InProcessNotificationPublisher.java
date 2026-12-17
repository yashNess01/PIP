package com.company.catalogsync.notification.impl;

import com.company.catalogsync.notification.EmailNotifier;
import com.company.catalogsync.notification.NotificationPublisher;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;


/** local-fs fallback: no SNS/SQS; the event is logged and emailed directly. */
@Slf4j
@RequiredArgsConstructor
public class InProcessNotificationPublisher implements NotificationPublisher {

    private final EmailNotifier emailNotifier;

    @Override
    public void publish(String eventType, String payloadJson) {
        log.info("Notification {}: {}", eventType, payloadJson);
        emailNotifier.deliver(payloadJson);
    }
}
