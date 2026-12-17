package com.company.catalogsync.service.impl;

import com.company.catalogsync.config.CatalogSyncProperties;
import com.company.catalogsync.entity.SyncRunEntity;
import com.company.catalogsync.enums.FeedType;
import com.company.catalogsync.enums.Role;
import com.company.catalogsync.enums.RunStatus;
import com.company.catalogsync.enums.SourceType;
import com.company.catalogsync.exception.BusinessException;
import com.company.catalogsync.ingestion.RunExecutor;
import com.company.catalogsync.lock.PartnerLock;
import com.company.catalogsync.model.AccessScope;
import com.company.catalogsync.model.PartnerConfig;
import com.company.catalogsync.repository.SyncRunRepository;
import com.company.catalogsync.repository.jdbc.RunJdbcRepository;
import com.company.catalogsync.repository.jdbc.StagingJdbcRepository;
import com.company.catalogsync.service.PartnerConfigService;
import com.company.catalogsync.service.PromotionService;
import com.company.catalogsync.service.RunService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("Quarantined runs: an admin approves, an uploader confirms or cancels their own file")
class QuarantineServiceImplTest {

    private static final AccessScope ADMIN = AccessScope.system("admin");
    private static final AccessScope UPLOADER = new AccessScope("ambient-feed", Role.PARTNER, 1L);

    private final SyncRunRepository runs = mock(SyncRunRepository.class);
    private final PartnerConfigService partners = mock(PartnerConfigService.class);
    private final PartnerLock locks = mock(PartnerLock.class);
    private final PartnerLock.RunLock lock = mock(PartnerLock.RunLock.class);
    private final PromotionService promotion = mock(PromotionService.class);
    private final StagingJdbcRepository staging = mock(StagingJdbcRepository.class);
    private final RunExecutor executor = mock(RunExecutor.class);
    private final RunService runService = mock(RunService.class);
    private final RunJdbcRepository runJdbc = mock(RunJdbcRepository.class);
    private final CatalogSyncProperties props = mock(CatalogSyncProperties.class);
    private final QuarantineServiceImpl service = new QuarantineServiceImpl(runs, partners, locks, promotion,
            runService, staging, runJdbc, executor, props);

    private final SyncRunEntity run = new SyncRunEntity();

    @BeforeEach
    void quarantinedRun() {
        run.setId(7L);
        run.setRunUuid("run-7");
        run.setPartnerId(1L);
        run.setStatus(RunStatus.QUARANTINED);
        run.setTotalCount(10);
        run.setValidCount(8);
        run.setRejectedCount(2);
        run.setSourceType(SourceType.UPLOAD);
        run.setTriggeredBy("ambient-feed");
        run.setErrorCode("F-DEACT-CONFIRM");
        run.setFinishedAt(Instant.now());
        when(props.uploads()).thenReturn(new CatalogSyncProperties.Uploads(false, Duration.ofSeconds(30), new BigDecimal("50"),
                Duration.ofHours(24), 20));
        when(runs.findByRunUuid("run-7")).thenReturn(Optional.of(run));
        when(partners.byId(1L)).thenReturn(new PartnerConfig(1L, "AMBIENT", "Ambient", FeedType.FULL, SourceType.UPLOAD,
                null, null, 500, null, null, null, null, null, true));
        when(locks.tryLock("AMBIENT")).thenReturn(Optional.of(lock));
    }

    @Test
    void approveIsSubmittedWhenEveryValidRowIsStaged() {
        when(staging.countValid(7L)).thenReturn(8);

        assertThat(service.approve("run-7", ADMIN)).isEqualTo("run-7");

        verify(executor).submit(eq("run-7"), any(), any());
        verify(lock, never()).unlock();   // the background task releases it
    }

    @Test
    void approveIsRefusedWhenStagedRowsAreGone() {
        when(staging.countValid(7L)).thenReturn(0);
        assertRefused("STAGED_ROWS_MISSING");
    }

    @Test
    void approveIsRefusedWhenSomeStagedRowsAreGone() {
        when(staging.countValid(7L)).thenReturn(5);
        assertRefused("STAGED_ROWS_MISSING");
    }

    @Test
    void approveIsRefusedWhenTheRunHasNoValidRows() {
        run.setValidCount(0);
        assertRefused("NO_VALID_ROWS");
    }

    @Test
    void uploaderConfirmsTheirOwnUpload() {
        when(staging.countValid(7L)).thenReturn(8);

        assertThat(service.confirm("run-7", UPLOADER)).isEqualTo("run-7");

        verify(executor).submit(eq("run-7"), any(), any());
    }

    @Test
    void uploaderCancelsAndTheFileCanBeSentAgain() {
        assertThat(service.cancel("run-7", UPLOADER)).isEqualTo("run-7");

        verify(staging).deleteRun(7L);
        verify(runJdbc).forgetIngestedFile(7L);
        verify(runService).finish(any());
    }

    @Test
    void somebodyElsesUploadCannotBeConfirmed() {
        assertRefused(() -> service.confirm("run-7", new AccessScope("other-user", Role.OPERATOR, null)), 403, "NOT_YOUR_UPLOAD");
    }

    @Test
    void automaticFeedsAndLargeSwitchOffsNeedAnAdmin() {
        run.setErrorCode("F-DEACT-GUARD");
        assertRefused(() -> service.confirm("run-7", UPLOADER), 403, "ADMIN_APPROVAL_REQUIRED");
    }

    @Test
    void folderFilesAreNeverConfirmedByAUser() {
        run.setSourceType(SourceType.FOLDER);
        assertRefused(() -> service.confirm("run-7", UPLOADER), 403, "ADMIN_APPROVAL_REQUIRED");
    }

    @Test
    void confirmationExpires() {
        run.setFinishedAt(Instant.now().minus(Duration.ofHours(25)));
        assertRefused(() -> service.confirm("run-7", UPLOADER), 409, "CONFIRMATION_EXPIRED");
    }

    @Test
    void confirmIsRefusedAfterANewerFileWasLoaded() {
        when(runs.existsByPartnerIdAndRunModeAndStatusInAndFinishedAtAfter(any(), any(), any(), any())).thenReturn(true);
        assertRefused(() -> service.confirm("run-7", UPLOADER), 409, "NEWER_FILE_LOADED");
    }

    private void assertRefused(String code) {
        assertRefused(() -> service.approve("run-7", ADMIN), 409, code);
    }

    private void assertRefused(org.assertj.core.api.ThrowableAssert.ThrowingCallable call, int status, String code) {
        assertThatThrownBy(call)
                .isInstanceOfSatisfying(BusinessException.class, e -> {
                    assertThat(e.status()).isEqualTo(status);
                    assertThat(e.code()).isEqualTo(code);
                });
        verify(executor, never()).submit(any(), any(), any());
        verify(promotion, never()).promote(any());
        verify(lock).unlock();
    }
}
