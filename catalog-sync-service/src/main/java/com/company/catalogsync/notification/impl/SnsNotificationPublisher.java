package com.company.catalogsync.notification.impl;

import com.company.catalogsync.notification.NotificationPublisher;

import lombok.RequiredArgsConstructor;
import software.amazon.awssdk.services.sns.SnsClient;
import software.amazon.awssdk.services.sns.model.MessageAttributeValue;
import software.amazon.awssdk.services.sns.model.PublishRequest;

import java.util.Map;

/** Publishes events to the SNS topic catalog-sync-alerts (profiles aws and aws-dev). */
@RequiredArgsConstructor
public class SnsNotificationPublisher implements NotificationPublisher {

    private final SnsClient sns;
    private final String topicArn;

    @Override
    public void publish(String eventType, String payloadJson) {
        sns.publish(PublishRequest.builder()
                .topicArn(topicArn)
                .message(payloadJson)
                .messageAttributes(Map.of("eventType", MessageAttributeValue.builder().dataType("String").stringValue(eventType).build()))
                .build());
    }
}
