package com.company.catalogsync.service.impl;

import com.company.catalogsync.config.CatalogSyncProperties;
import com.company.catalogsync.dto.response.ApiClientCreated;
import com.company.catalogsync.entity.ApiClientEntity;
import com.company.catalogsync.enums.Role;
import com.company.catalogsync.model.AccessScope;
import com.company.catalogsync.repository.ApiClientRepository;
import com.company.catalogsync.repository.PartnerRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@DisplayName("API key rotation: previous key expires after the configured grace period")
class ApiClientServiceImplTest {

    private final ApiClientRepository clients = mock(ApiClientRepository.class);
    private final CatalogSyncProperties props = mock(CatalogSyncProperties.class, RETURNS_DEEP_STUBS);
    private final ApiClientServiceImpl service = new ApiClientServiceImpl(clients, mock(PartnerRepository.class), props);

    @Test
    void rotateKeepsThePreviousKeyForTheGracePeriodAndSaysUntilWhen() {
        when(props.retention().rotatedKeyGrace()).thenReturn(Duration.ofDays(7));
        ApiClientEntity c = new ApiClientEntity();
        c.setClientId("yousta-local");
        c.setKeyHash("old-hash");
        c.setRole(Role.VIEWER);
        when(clients.findByClientId("yousta-local")).thenReturn(Optional.of(c));

        Instant before = Instant.now();
        ApiClientCreated r = service.rotate("yousta-local", AccessScope.system("admin"));

        assertThat(c.getSecondaryKeyHash()).isEqualTo("old-hash");
        assertThat(c.getKeyHash()).isEqualTo(ApiClientServiceImpl.hash(r.apiKey()));
        assertThat(r.previousKeyExpiresAt()).isEqualTo(c.getSecondaryKeyExpiresAt())
                .isBetween(before.plus(Duration.ofDays(7)), Instant.now().plus(Duration.ofDays(7)));
    }

    @Test
    void cleanupClearsOnlyExpiredPreviousKeys() {
        ApiClientEntity expired = new ApiClientEntity();
        expired.setClientId("a");
        expired.setSecondaryKeyHash("old");
        expired.setSecondaryKeyExpiresAt(Instant.now().minusSeconds(5));
        when(clients.findExpiredPreviousKeys(any())).thenReturn(List.of(expired));

        assertThat(service.clearExpiredPreviousKeys()).isEqualTo(1);
        assertThat(expired.getSecondaryKeyHash()).isNull();
        assertThat(expired.getSecondaryKeyExpiresAt()).isNull();
    }
}
