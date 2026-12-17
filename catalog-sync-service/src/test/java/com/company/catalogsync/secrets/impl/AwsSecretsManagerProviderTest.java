package com.company.catalogsync.secrets.impl;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.services.secretsmanager.SecretsManagerClient;
import software.amazon.awssdk.services.secretsmanager.model.GetSecretValueRequest;
import software.amazon.awssdk.services.secretsmanager.model.GetSecretValueResponse;
import software.amazon.awssdk.services.secretsmanager.model.ResourceNotFoundException;
import software.amazon.awssdk.services.secretsmanager.model.SecretsManagerException;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("AWS Secrets Manager provider: lookup, 5-minute cache, errors")
class AwsSecretsManagerProviderTest {

    private static final String NAME = "catalog-sync/partners/FRESHMART";
    private final SecretsManagerClient client = mock(SecretsManagerClient.class);
    private final AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-12-09T00:00:00Z"));
    private final Clock clock = new Clock() {
        @Override public ZoneOffset getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(java.time.ZoneId zone) { return this; }
        @Override public Instant instant() { return now.get(); }
    };
    private final AwsSecretsManagerProvider provider = new AwsSecretsManagerProvider(client, clock);

    private static GetSecretValueResponse value(String v) {
        return GetSecretValueResponse.builder().secretString(v).build();
    }

    @Test
    void readsTheSecretStringById() {
        when(client.getSecretValue(any(GetSecretValueRequest.class))).thenReturn(value("api-key-1"));
        assertThat(provider.get(NAME)).contains("api-key-1");
        verify(client).getSecretValue(GetSecretValueRequest.builder().secretId(NAME).build());
    }

    @Test
    void cachesForFiveMinutesThenPicksUpARotatedValue() {
        when(client.getSecretValue(any(GetSecretValueRequest.class))).thenReturn(value("old"), value("rotated"));
        assertThat(provider.get(NAME)).contains("old");
        now.set(now.get().plus(Duration.ofMinutes(4)));
        assertThat(provider.get(NAME)).contains("old");
        verify(client, times(1)).getSecretValue(any(GetSecretValueRequest.class));

        now.set(now.get().plus(Duration.ofMinutes(2)));
        assertThat(provider.get(NAME)).contains("rotated");
        verify(client, times(2)).getSecretValue(any(GetSecretValueRequest.class));
    }

    @Test
    void missingSecretIsEmpty() {
        when(client.getSecretValue(any(GetSecretValueRequest.class)))
                .thenThrow(ResourceNotFoundException.builder().message("not found").build());
        assertThat(provider.get(NAME)).isEmpty();
    }

    @Test
    void otherAwsErrorsAreNotHidden() {
        when(client.getSecretValue(any(GetSecretValueRequest.class)))
                .thenThrow(SecretsManagerException.builder().message("AccessDenied").build());
        assertThatThrownBy(() -> provider.get(NAME)).isInstanceOf(SecretsManagerException.class);
    }

    @Test
    void describesItselfWithoutValues() {
        assertThat(provider.describe()).isEqualTo("AWS (AWS Secrets Manager)");
    }
}
