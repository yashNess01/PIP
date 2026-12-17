package com.company.catalogsync.service.impl;

import com.company.catalogsync.config.CatalogSyncProperties;
import com.company.catalogsync.dto.response.DeactivationPreview;
import com.company.catalogsync.dto.response.DeactivationView;
import com.company.catalogsync.dto.response.PageResult;
import com.company.catalogsync.dto.response.UploadReport;
import com.company.catalogsync.dto.response.UploadReport.Result;
import com.company.catalogsync.entity.SyncRunEntity;
import com.company.catalogsync.enums.FeedType;
import com.company.catalogsync.enums.ReasonCode;
import com.company.catalogsync.enums.RunStatus;
import com.company.catalogsync.enums.TriggerType;
import com.company.catalogsync.model.AccessScope;
import com.company.catalogsync.model.PartnerConfig;
import com.company.catalogsync.model.RejectLine;
import com.company.catalogsync.notification.OutboxWriter;
import com.company.catalogsync.notification.RejectDetailsLoader;
import com.company.catalogsync.repository.jdbc.ProductUpsertJdbcRepository;
import com.company.catalogsync.repository.jdbc.StagingJdbcRepository;
import com.company.catalogsync.service.PartnerConfigService;
import com.company.catalogsync.service.RunQueryService;
import com.company.catalogsync.service.UploadReportService;
import com.company.catalogsync.util.Paging;
import com.company.catalogsync.util.RunPolicies;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/** Builds the answer an uploader sees: the same report for a direct response, a dry run and a later GET. */
@Service
@RequiredArgsConstructor
@Slf4j
public class UploadReportServiceImpl implements UploadReportService {

    private final RunQueryService runs;
    private final PartnerConfigService partners;
    private final RejectDetailsLoader rejectDetails;
    private final StagingJdbcRepository staging;
    private final ProductUpsertJdbcRepository products;
    private final CatalogSyncProperties props;

    @Override
    public UploadReport report(String runUuid, AccessScope scope) {
        log.debug("report: runUuid={}", runUuid);
        SyncRunEntity run = runs.find(runUuid, scope);
        PartnerConfig partner = partners.byId(run.getPartnerId());
        BigDecimal threshold = partner.rejectThresholdPct() == null
                ? props.defaults().rejectThresholdPct() : partner.rejectThresholdPct();
        List<RejectLine> rejects = run.getRejectedCount() == 0 ? List.of()
                : firstRows(rejectDetails.load(runUuid), props.uploads().maxRowsInResponse());
        return new UploadReport(run.getRunUuid(), run.getStatus().dbValue(), result(run), OutboxWriter.statusText(run), partner.code(),
                run.getFileName(), RunQueryServiceImpl.counts(run), run.getRejectRatio(), threshold, run.getErrorCode(),
                run.getErrorMessage(), rejects, preview(run, partner));
    }

    @Override
    public PageResult<DeactivationView> deactivations(String runUuid, Integer page, Integer size, AccessScope scope) {
        log.debug("deactivations: runUuid={}, page={}, size={}", runUuid, page, size);
        SyncRunEntity run = runs.find(runUuid, scope);
        PartnerConfig partner = partners.byId(run.getPartnerId());
        Pageable p = Paging.of(page, size, null, Map.of(), Sort.unsorted());
        if (!canPreview(run, partner)) {
            return new PageResult<>(List.of(), p.getPageNumber(), p.getPageSize(), 0, 0);
        }
        long total = staging.countActiveNotInRun(run.getId(), partner.id());
        int pages = (int) ((total + p.getPageSize() - 1) / p.getPageSize());
        return new PageResult<>(missing(run, partner, p.getOffset(), p.getPageSize()), p.getPageNumber(), p.getPageSize(), total, pages);
    }

    /** Only a FULL file that has not been decided yet, and only while its rows are still staged, can switch products off. */
    private boolean canPreview(SyncRunEntity run, PartnerConfig partner) {
        return partner.feedType() == FeedType.FULL && run.getTriggerType() != TriggerType.RESUBMIT
                && (run.getStatus() == RunStatus.QUARANTINED || run.getStatus() == RunStatus.VALIDATED)
                && run.getValidCount() > 0 && staging.countValid(run.getId()) == run.getValidCount();
    }

    private DeactivationPreview preview(SyncRunEntity run, PartnerConfig partner) {
        if (!canPreview(run, partner)) {
            return null;
        }
        long total = staging.countActiveNotInRun(run.getId(), partner.id());
        if (total == 0) {
            return null;
        }
        long active = products.countActive(partner.id());
        BigDecimal guard = partner.deactivationGuardPct() == null
                ? props.defaults().deactivationGuardPct() : partner.deactivationGuardPct();
        String decidedBy = null;
        Instant confirmBefore = null;
        if (run.getStatus() == RunStatus.QUARANTINED) {
            boolean uploader = ReasonCode.F_DEACT_CONFIRM.code().equals(run.getErrorCode());
            decidedBy = uploader ? DeactivationPreview.UPLOADER : DeactivationPreview.ADMIN;
            confirmBefore = uploader && run.getFinishedAt() != null
                    ? run.getFinishedAt().plus(props.uploads().confirmExpiresAfter()) : null;
        } else if (RunPolicies.exceedsDeactivationGuard(total, active, guard)) {
            decidedBy = RunPolicies.percent(total, active).compareTo(props.uploads().confirmMaxPct()) <= 0
                    ? DeactivationPreview.UPLOADER : DeactivationPreview.ADMIN;
        }
        return new DeactivationPreview(total, active, RunPolicies.percent(total, active), guard, decidedBy, confirmBefore,
                missing(run, partner, 0, props.uploads().maxRowsInResponse()));
    }

    private List<DeactivationView> missing(SyncRunEntity run, PartnerConfig partner, long offset, int limit) {
        return staging.findActiveNotInRun(run.getId(), partner.id(), offset, limit).stream()
                .map(m -> new DeactivationView(m.gtin(), m.sku(), m.name(),
                        m.rowRejected() ? DeactivationView.ROW_REJECTED : DeactivationView.NOT_IN_FILE))
                .toList();
    }

    static Result result(SyncRunEntity run) {
        return switch (run.getStatus()) {
            case IN_PROGRESS -> Result.IN_PROGRESS;
            case SUCCEEDED -> Result.LOADED;
            case COMPLETED_WITH_REJECTS -> Result.LOADED_WITH_REJECTS;
            case QUARANTINED -> ReasonCode.F_DEACT_CONFIRM.code().equals(run.getErrorCode())
                    ? Result.CONFIRMATION_REQUIRED : Result.ADMIN_APPROVAL_REQUIRED;
            case DISCARDED -> Result.CANCELLED;
            case REJECTED_FILE -> Result.FILE_REJECTED;
            case SKIPPED_DUPLICATE -> Result.DUPLICATE;
            case VALIDATED -> Result.VALIDATED;
            case FAILED -> Result.FAILED;
        };
    }

    /** All reasons of the first rows: a row with two problems gives two lines, so rows are counted, not lines. */
    static List<RejectLine> firstRows(List<RejectLine> lines, int maxRows) {
        List<Integer> rows = lines.stream().map(RejectLine::rowNumber).distinct().limit(maxRows).toList();
        return rows.isEmpty() ? List.of() : lines.stream().filter(l -> l.rowNumber() <= rows.getLast()).toList();
    }
}
