package com.company.catalogsync.secrets.impl;

import com.company.catalogsync.secrets.SecretsProvider;

import software.amazon.awssdk.services.secretsmanager.SecretsManagerClient;
import software.amazon.awssdk.services.secretsmanager.model.GetSecretValueRequest;
import software.amazon.awssdk.services.secretsmanager.model.ResourceNotFoundException;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * AWS Secrets Manager, with a 5-minute cache: a run does not call AWS for every page,
 * and a rotated secret is picked up within 5 minutes. A missing secret is an empty result; any other AWS
 * error is thrown so the run fails with a clear message instead of using a stale or empty credential.
 */
public class AwsSecretsManagerProvider implements SecretsProvider {

    static final Duration TTL = Duration.ofMinutes(5);
    private final SecretsManagerClient client;
    private final Clock clock;
    private final Map<String, Cached> cache = new ConcurrentHashMap<>();

    public AwsSecretsManagerProvider(SecretsManagerClient client) {
        this(client, Clock.systemUTC());
    }

    public AwsSecretsManagerProvider(SecretsManagerClient client, Clock clock) {
        this.client = client;
        this.clock = clock;
    }

    @Override
    public String describe() {
        return "AWS (AWS Secrets Manager)";
    }

    @Override
    public Optional<String> get(String secretName) {
        if (secretName == null) {
            return Optional.empty();
        }
        Cached c = cache.get(secretName);
        if (c != null && c.at.plus(TTL).isAfter(clock.instant())) {
            return Optional.of(c.value);
        }
        try {
            String value = client.getSecretValue(GetSecretValueRequest.builder().secretId(secretName).build()).secretString();
            cache.put(secretName, new Cached(value, clock.instant()));
            return Optional.ofNullable(value);
        } catch (ResourceNotFoundException e) {
            return Optional.empty();
        }
    }

    private record Cached(String value, Instant at) {
    }
}
