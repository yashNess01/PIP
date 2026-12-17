package com.company.catalogsync.service.impl;

import com.company.catalogsync.config.CatalogSyncProperties;
import com.company.catalogsync.dto.request.ContactCreate;
import com.company.catalogsync.dto.request.PartnerCreate;
import com.company.catalogsync.dto.response.PartnerView;
import com.company.catalogsync.entity.PartnerContactEntity;
import com.company.catalogsync.entity.PartnerEntity;
import com.company.catalogsync.enums.ApiAuthType;
import com.company.catalogsync.enums.ApiPagination;
import com.company.catalogsync.enums.FeedType;
import com.company.catalogsync.enums.Role;
import com.company.catalogsync.enums.SourceType;
import com.company.catalogsync.enums.SummaryMode;
import com.company.catalogsync.exception.BusinessException;
import com.company.catalogsync.model.AccessScope;
import com.company.catalogsync.repository.PartnerContactRepository;
import com.company.catalogsync.repository.PartnerRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("PartnerAdminService.create: onboarding rules for POST /api/v1/partners")
class PartnerAdminServiceImplTest {

    private static final AccessScope ADMIN = new AccessScope("local-admin", Role.ADMIN, null);

    @TempDir Path inbound;
    private final PartnerRepository partners = mock(PartnerRepository.class);
    private final PartnerContactRepository contacts = mock(PartnerContactRepository.class);
    private PartnerAdminServiceImpl service;

    @BeforeEach
    void setUp() {
        CatalogSyncProperties props = mock(CatalogSyncProperties.class);
        when(props.folder()).thenReturn(new CatalogSyncProperties.Folder(CatalogSyncProperties.FolderMode.SCHEDULED,
                Duration.ofSeconds(30), inbound, Duration.ofSeconds(10)));
        when(props.defaults()).thenReturn(new CatalogSyncProperties.Defaults(new BigDecimal("25"), new BigDecimal("20")));
        when(partners.saveAndFlush(any(PartnerEntity.class))).thenAnswer(i -> i.getArgument(0));
        service = new PartnerAdminServiceImpl(partners, contacts, props);
    }

    private static PartnerCreate folder(String code, List<ContactCreate> contacts) {
        return new PartnerCreate(code, "Zudio Retail", FeedType.FULL, SourceType.FOLDER,
                null, null, null, null, null, null, null, null, null, contacts);
    }

    private static PartnerCreate api(String baseUrl, ApiAuthType auth, String secretRef) {
        return new PartnerCreate("NEWAPI", "New API partner", FeedType.PARTIAL, SourceType.API,
                baseUrl, ApiPagination.PAGE, null, auth, secretRef, null, null, null, null, null);
    }

    @Test
    void folderPartnerGetsDefaultsNoApiSettingsAndItsInboundFolder() {
        PartnerView v = service.create(folder("ZUDIO2", List.of(new ContactCreate("Data team", "data@zudio.example", null, false))), ADMIN);

        assertThat(v.code()).isEqualTo("ZUDIO2");
        assertThat(v.sourceType()).isEqualTo("FOLDER");
        assertThat(v.apiAuthType()).isEqualTo("NONE");
        assertThat(v.apiBaseUrl()).isNull();
        assertThat(v.apiPageSize()).isEqualTo(500);
        assertThat(v.rejectThresholdPct()).isEqualByComparingTo("25");
        assertThat(v.deactivationGuardPct()).isEqualByComparingTo("20");
        assertThat(v.summaryMode()).isEqualTo(SummaryMode.EVERY_RUN.dbValue());
        assertThat(v.enabled()).isTrue();
        assertThat(Files.isDirectory(inbound.resolve("ZUDIO2"))).isTrue();

        ArgumentCaptor<PartnerContactEntity> contact = ArgumentCaptor.forClass(PartnerContactEntity.class);
        verify(contacts).save(contact.capture());
        assertThat(contact.getValue().getEmail()).isEqualTo("data@zudio.example");
        assertThat(contact.getValue().isNotifySummary()).isTrue();
        assertThat(contact.getValue().isNotifyFailures()).isFalse();
    }

    @Test
    void duplicateCodeIs409AndNothingIsSaved() {
        when(partners.existsByCode("ZUDIO")).thenReturn(true);
        assertThatThrownBy(() -> service.create(folder("ZUDIO", null), ADMIN))
                .isInstanceOfSatisfying(BusinessException.class, e -> {
                    assertThat(e.status()).isEqualTo(409);
                    assertThat(e.code()).isEqualTo("PARTNER_EXISTS");
                });
        verify(partners, never()).saveAndFlush(any());
    }

    @Test
    void apiPartnerNeedsBaseUrlPaginationAuthAndSecret() {
        PartnerCreate missing = new PartnerCreate("NEWAPI", "New", FeedType.PARTIAL, SourceType.API,
                null, null, null, null, null, null, null, null, null, null);
        assertThatThrownBy(() -> service.create(missing, ADMIN))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo("INVALID_PARTNER"))
                .hasMessageContaining("apiBaseUrl is required").hasMessageContaining("apiPagination")
                .hasMessageContaining("apiAuthType");
        assertThatThrownBy(() -> service.create(api("https://p.example/api", ApiAuthType.API_KEY, null), ADMIN))
                .hasMessageContaining("apiSecretRef is required when apiAuthType is API_KEY");
        assertThatThrownBy(() -> service.create(api("ftp://p.example", ApiAuthType.NONE, null), ADMIN))
                .hasMessageContaining("absolute http or https URL");
        verify(partners, never()).saveAndFlush(any());
    }

    @Test
    void validApiPartnerKeepsItsSettings() {
        PartnerView v = service.create(api("https://p.example/api", ApiAuthType.API_KEY, "catalog-sync/partners/NEWAPI"), ADMIN);
        assertThat(v.apiBaseUrl()).isEqualTo("https://p.example/api");
        assertThat(v.apiPagination()).isEqualTo("PAGE");
        assertThat(v.apiAuthType()).isEqualTo("API_KEY");
        assertThat(v.apiSecretRef()).isEqualTo("catalog-sync/partners/NEWAPI");
        assertThat(Files.exists(inbound.resolve("NEWAPI"))).isFalse();
    }

    @Test
    void nonApiPartnerMustNotSendApiSettings() {
        PartnerCreate c = new PartnerCreate("UPCO", "Upload Co", FeedType.PARTIAL, SourceType.UPLOAD,
                "https://x.example", null, 100, null, null, null, null, null, null, null);
        assertThatThrownBy(() -> service.create(c, ADMIN))
                .hasMessageContaining("apiBaseUrl, apiPageSize only apply to sourceType API (this partner is UPLOAD)");
    }

    @Test
    void repeatedContactEmailIsRefused() {
        List<ContactCreate> two = List.of(new ContactCreate("A", "data@zudio.example", null, null),
                new ContactCreate("B", "DATA@zudio.example", null, null));
        assertThatThrownBy(() -> service.create(folder("ZUDIO3", two), ADMIN)).hasMessageContaining("listed twice");
        verify(contacts, times(0)).save(any());
    }
}
