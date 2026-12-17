package com.company.catalogsync.notification;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.DeleteMessageRequest;
import software.amazon.awssdk.services.sqs.model.Message;
import software.amazon.awssdk.services.sqs.model.ReceiveMessageRequest;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Email notifier fed by the SQS queue subscribed to the SNS topic. A message is deleted only after the
 * email is sent; otherwise it becomes visible again and after 3 receives moves to the DLQ (redrive policy).
 */
@Slf4j
@RequiredArgsConstructor
public class SqsAlertConsumer {

    private final SqsClient sqs;
    private final String queueUrl;
    private final EmailNotifier notifier;
    private final JsonMapper json;

    /** One long poll (up to 10 messages, 10 s wait). */
    public int poll() {
        var messages = sqs.receiveMessage(ReceiveMessageRequest.builder().queueUrl(queueUrl)
                .maxNumberOfMessages(10).waitTimeSeconds(10).build()).messages();
        int done = 0;
        for (Message m : messages) {
            try {
                notifier.deliver(unwrap(m.body()));
                sqs.deleteMessage(DeleteMessageRequest.builder().queueUrl(queueUrl).receiptHandle(m.receiptHandle()).build());
                done++;
            } catch (RuntimeException e) {
                log.warn("Alert message {} not delivered, will be retried: {}", m.messageId(), e.getMessage());
            }
        }
        return done;
    }

    /** Accepts raw delivery or the SNS envelope {"Type":"Notification","Message":"..."}. */
    String unwrap(String body) {
        JsonNode node = json.readTree(body);
        if (node.has("Type") && node.has("Message") && "Notification".equals(node.get("Type").asString())) {
            return node.get("Message").asString();
        }
        return body;
    }
}
