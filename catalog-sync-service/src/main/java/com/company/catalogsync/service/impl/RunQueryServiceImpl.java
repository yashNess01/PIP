package com.company.catalogsync.service.impl;

import com.company.catalogsync.dto.request.RunFilter;
import com.company.catalogsync.dto.response.PageResult;
import com.company.catalogsync.dto.response.ReasonCountView;
import com.company.catalogsync.dto.response.RunDetail;
import com.company.catalogsync.dto.response.RunSummary;
import com.company.catalogsync.entity.PartnerEntity;
import com.company.catalogsync.entity.SyncRunEntity;
import com.company.catalogsync.enums.Resolution;
import com.company.catalogsync.exception.NotFoundException;
import com.company.catalogsync.model.AccessScope;
import com.company.catalogsync.notification.OutboxWriter;
import com.company.catalogsync.repository.PartnerRepository;
import com.company.catalogsync.repository.SyncRunRepository;
import com.company.catalogsync.repository.jdbc.RejectJdbcRepository;
import com.company.catalogsync.service.RunQueryService;
import com.company.catalogsync.util.Paging;

import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Run history and run detail. */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
@Slf4j
public class RunQueryServiceImpl implements RunQueryService {

    private static final Map<String, String> SORTABLE = Map.of("startedAt", "startedAt", "finishedAt", "finishedAt",
            "status", "status");

    private final SyncRunRepository runs;
    private final PartnerRepository partners;
    private final RejectJdbcRepository rejects;

    @Override
    public PageResult<RunSummary> list(RunFilter f, Integer page, Integer size, String sort, AccessScope scope) {
        log.debug("list: partnerCode={}, status={}, trigger={}, page={}, size={}", f.partnerCode(), f.status(), f.trigger(), page, size);
        Long partnerId = scope.effectivePartner(f.partnerCode() == null ? null
                : partners.findByCode(f.partnerCode().trim().toUpperCase()).map(PartnerEntity::getId).orElse(-1L));
        Specification<SyncRunEntity> spec = (root, q, cb) -> {
            List<Predicate> ps = new ArrayList<>();
            if (partnerId != null) {
                ps.add(cb.equal(root.get("partnerId"), partnerId));
            }
            if (f.status() != null) {
                ps.add(cb.equal(root.get("status"), f.status()));
            }
            if (f.trigger() != null) {
                ps.add(cb.equal(root.get("triggerType"), f.trigger()));
            }
            if (f.from() != null) {
                ps.add(cb.greaterThanOrEqualTo(root.get("startedAt"), f.from()));
            }
            if (f.to() != null) {
                ps.add(cb.lessThan(root.get("startedAt"), f.to()));
            }
            return cb.and(ps.toArray(Predicate[]::new));
        };
        Page<SyncRunEntity> result = runs.findAll(spec, Paging.of(page, size, sort, SORTABLE, Sort.by(Sort.Direction.DESC, "startedAt")));
        Map<Long, String> codes = new HashMap<>();
        partners.findAllById(result.getContent().stream().map(SyncRunEntity::getPartnerId).distinct().toList())
                .forEach(p -> codes.put(p.getId(), p.getCode()));
        PageResult<RunSummary> body = PageResult.of(result, r -> new RunSummary(r.getRunUuid(), codes.get(r.getPartnerId()), r.getStatus().dbValue(),
                OutboxWriter.statusText(r), r.getRunMode().dbValue(), r.getTriggerType().dbValue(), r.getSourceType().dbValue(),
                r.getFileName(), counts(r), r.getRejectRatio(), r.getStartedAt(), r.getFinishedAt()));
        log.debug("list: returned {} of {} runs", body.content().size(), body.totalElements());
        return body;
    }

    @Override
    public RunDetail get(String runUuid, AccessScope scope) {
        log.debug("get: runUuid={}", runUuid);
        SyncRunEntity r = find(runUuid, scope);
        String code = partners.findById(r.getPartnerId()).map(PartnerEntity::getCode).orElse(null);
        String parent = r.getParentRunId() == null ? null : runs.findById(r.getParentRunId()).map(SyncRunEntity::getRunUuid).orElse(null);
        Map<String, Long> resolution = new LinkedHashMap<>();
        Map<Resolution, Long> counts = rejects.resolutionCounts(r.getId());
        resolution.put("open", counts.getOrDefault(Resolution.OPEN, 0L));
        resolution.put("resolved", counts.getOrDefault(Resolution.RESOLVED, 0L));
        RunDetail detail = new RunDetail(r.getRunUuid(), code, r.getStatus().dbValue(), OutboxWriter.statusText(r), r.getRunMode().dbValue(),
                r.getTriggerType().dbValue(), r.getSourceType().dbValue(), r.getTriggeredBy(), r.getFileName(), r.getFileSize(),
                r.getFileHash(), counts(r), r.getRejectRatio(),
                rejects.topReasons(r.getId(), 5).stream().map(x -> new ReasonCountView(x.code(), x.count())).toList(),
                resolution, r.getErrorCode(), r.getErrorMessage(), r.getAttempt(), parent, r.getDecidedBy(), r.getDecidedAt(),
                r.getInstanceId(), r.getStartedAt(), r.getHeartbeatAt(), r.getFinishedAt());
        log.debug("get: runUuid={}, status={}", runUuid, detail.status());
        return detail;
    }

    /** The run if it exists and the caller may see it; otherwise 404 (never 403, so nothing leaks). */
    @Override
    public SyncRunEntity find(String runUuid, AccessScope scope) {
        log.debug("find: runUuid={}", runUuid);
        SyncRunEntity result = runs.findByRunUuid(runUuid).filter(r -> scope.canSee(r.getPartnerId()))
                .orElseThrow(() -> new NotFoundException("Run " + runUuid + " not found"));
        log.debug("find: runUuid={} found", runUuid);
        return result;
    }

    static Map<String, Integer> counts(SyncRunEntity r) {
        Map<String, Integer> c = new LinkedHashMap<>();
        c.put("total", r.getTotalCount());
        c.put("valid", r.getValidCount());
        c.put("rejected", r.getRejectedCount());
        c.put("inserted", r.getInsertedCount());
        c.put("updated", r.getUpdatedCount());
        c.put("unchanged", r.getUnchangedCount());
        c.put("deactivated", r.getDeactivatedCount());
        return c;
    }
}
