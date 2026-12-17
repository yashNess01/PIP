package com.company.catalogsync.entity;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("API key rotation: the previous key works only until its grace period ends")
class ApiClientEntityTest {

    private static final Instant NOW = Instant.parse("2026-12-14T10:00:00Z");

    @Test
    void currentKeyAlwaysPreviousKeyOnlyBeforeItsExpiry() {
        ApiClientEntity c = new ApiClientEntity();
        c.setKeyHash("new");
        c.setSecondaryKeyHash("old");
        c.setSecondaryKeyExpiresAt(NOW.plusSeconds(60));

        assertThat(c.acceptsKeyHash("new", NOW)).isTrue();
        assertThat(c.acceptsKeyHash("old", NOW)).isTrue();
        assertThat(c.isExpiredPreviousKey("old", NOW)).isFalse();

        assertThat(c.acceptsKeyHash("old", NOW.plusSeconds(60))).isFalse();
        assertThat(c.isExpiredPreviousKey("old", NOW.plusSeconds(61))).isTrue();
        assertThat(c.acceptsKeyHash("new", NOW.plusSeconds(3600))).isTrue();
        assertThat(c.acceptsKeyHash("other", NOW)).isFalse();
        assertThat(c.isExpiredPreviousKey("other", NOW)).isFalse();
    }

    @Test
    void aPreviousKeyWithoutExpiryIsNeverAccepted() {
        ApiClientEntity c = new ApiClientEntity();
        c.setKeyHash("new");
        c.setSecondaryKeyHash("old");
        assertThat(c.acceptsKeyHash("old", NOW)).isFalse();
    }
}
