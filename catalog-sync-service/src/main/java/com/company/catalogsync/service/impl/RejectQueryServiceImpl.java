package com.company.catalogsync.service.impl;

import com.company.catalogsync.dto.request.RejectSearch;
import com.company.catalogsync.dto.response.PageResult;
import com.company.catalogsync.dto.response.RejectView;
import com.company.catalogsync.entity.PartnerEntity;
import com.company.catalogsync.entity.RejectedRecordEntity;
import com.company.catalogsync.entity.SyncRunEntity;
import com.company.catalogsync.enums.Resolution;
import com.company.catalogsync.exception.NotFoundException;
import com.company.catalogsync.export.RejectFileWriter;
import com.company.catalogsync.model.AccessScope;
import com.company.catalogsync.repository.PartnerRepository;
import com.company.catalogsync.repository.RejectedRecordRepository;
import com.company.catalogsync.repository.SyncRunRepository;
import com.company.catalogsync.service.RejectQueryService;
import com.company.catalogsync.service.RunQueryService;
import com.company.catalogsync.storage.ObjectStorage;
import com.company.catalogsync.util.Paging;

import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Rejected records: per run (JSON or CSV export) and searched across runs. */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
@Slf4j
public class RejectQueryServiceImpl implements RejectQueryService {

    private static final Map<String, String> SORTABLE = Map.of("rowNumber", "rowNum", "createdAt", "createdAt");
    private static final TypeReference<List<Map<String, String>>> REASONS = new TypeReference<>() { };

    private final RejectedRecordRepository rejects;
    private final SyncRunRepository runs;
    private final PartnerRepository partners;
    private final RunQueryService runQueries;
    private final ObjectStorage storage;
    private final JsonMapper json;
    private final RejectFileWriter rejectFile;

    @Override
    public PageResult<RejectView> forRun(String runUuid, String reasonCode, Resolution resolution, Integer page, Integer size,
                                         String sort, AccessScope scope) {
        log.debug("forRun: runUuid={}, reasonCode={}, resolution={}, page={}, size={}", runUuid, reasonCode, resolution, page, size);
        SyncRunEntity run = runQueries.find(runUuid, scope);
        Specification<RejectedRecordEntity> spec = (root, q, cb) -> {
            List<Predicate> ps = new ArrayList<>();
            ps.add(cb.equal(root.get("runId"), run.getId()));
            if (reasonCode != null) {
                ps.add(cb.equal(root.get("primaryReasonCode"), reasonCode));
            }
            if (resolution != null) {
                ps.add(cb.equal(root.get("resolution"), resolution));
            }
            return cb.and(ps.toArray(Predicate[]::new));
        };
        PageResult<RejectView> result = page(spec, Paging.of(page, size, sort, SORTABLE, Sort.by("rowNum")));
        log.debug("forRun: runUuid={}, returned {} of {} rejects", runUuid, result.content().size(), result.totalElements());
        return result;
    }

    /** "Why wasn't my product updated?": rejects across runs by partner, GTIN, SKU, reason and time. */
    @Override
    public PageResult<RejectView> search(RejectSearch f, Integer page, Integer size, String sort, AccessScope scope) {
        log.debug("search: partnerCode={}, gtin={}, sku={}, reasonCode={}, page={}, size={}",
                f.partnerCode(), f.gtin(), f.sku(), f.reasonCode(), page, size);
        Long partnerId = scope.effectivePartner(f.partnerCode() == null ? null
                : partners.findByCode(f.partnerCode().trim().toUpperCase()).map(PartnerEntity::getId).orElse(-1L));
        Specification<RejectedRecordEntity> spec = (root, q, cb) -> {
            List<Predicate> ps = new ArrayList<>();
            if (partnerId != null) {
                ps.add(cb.equal(root.get("partnerId"), partnerId));
            }
            if (f.gtin() != null) {
                String g = f.gtin().trim();
                ps.add(cb.equal(root.get("gtin"), g));
            }
            if (f.sku() != null) {
                ps.add(cb.equal(root.get("partnerSku"), f.sku().trim()));
            }
            if (f.reasonCode() != null) {
                ps.add(cb.equal(root.get("primaryReasonCode"), f.reasonCode()));
            }
            if (f.from() != null) {
                ps.add(cb.greaterThanOrEqualTo(root.get("createdAt"), f.from()));
            }
            if (f.to() != null) {
                ps.add(cb.lessThan(root.get("createdAt"), f.to()));
            }
            return cb.and(ps.toArray(Predicate[]::new));
        };
        PageResult<RejectView> result = page(spec, Paging.of(page, size, sort, SORTABLE, Sort.by(Sort.Direction.DESC, "createdAt")));
        log.debug("search: returned {} of {} rejects", result.content().size(), result.totalElements());
        return result;
    }

    /**
     * Streams the rejected-rows file of a run (the same file the run summary email attaches): row_number,
     * reject_ref, every template column as received, error_description, how_to_fix. Open rejects only unless
     * includeResolved.
     */
    @Override
    public void exportCsv(String runUuid, boolean includeResolved, AccessScope scope, OutputStream out) throws IOException {
        log.debug("exportCsv: runUuid={}, includeResolved={}", runUuid, includeResolved);
        SyncRunEntity run = runQueries.find(runUuid, scope);
        rejectFile.write(run, includeResolved, out);
        log.debug("exportCsv: runUuid={} export complete", runUuid);
    }

    /** Streams the archived original input. */
    @Override
    public void downloadFile(String runUuid, AccessScope scope, OutputStream out) throws IOException {
        log.debug("downloadFile: runUuid={}", runUuid);
        SyncRunEntity run = runQueries.find(runUuid, scope);
        if (run.getRawLocation() == null) {
            throw new NotFoundException("Run " + runUuid + " has no archived file");
        }
        try (InputStream in = storage.open(run.getRawLocation())) {
            in.transferTo(out);
        }
        log.debug("downloadFile: runUuid={} download complete", runUuid);
    }

    @Override
    public String fileName(String runUuid, AccessScope scope) {
        log.debug("fileName: runUuid={}", runUuid);
        SyncRunEntity run = runQueries.find(runUuid, scope);
        String name = run.getFileName() == null ? run.getRunUuid() + ".csv" : run.getFileName();
        log.debug("fileName: runUuid={}, fileName={}", runUuid, name);
        return name;
    }

    private PageResult<RejectView> page(Specification<RejectedRecordEntity> spec, Pageable pageable) {
        Page<RejectedRecordEntity> result = rejects.findAll(spec, pageable);
        List<Long> runIds = new ArrayList<>();
        result.getContent().forEach(r -> {
            runIds.add(r.getRunId());
            if (r.getResolvedByRunId() != null) {
                runIds.add(r.getResolvedByRunId());
            }
        });
        Map<Long, String> uuids = new HashMap<>();
        runs.findAllById(runIds.stream().distinct().toList()).forEach(r -> uuids.put(r.getId(), r.getRunUuid()));
        Map<Long, String> codes = new HashMap<>();
        partners.findAllById(result.getContent().stream().map(RejectedRecordEntity::getPartnerId).distinct().toList())
                .forEach(p -> codes.put(p.getId(), p.getCode()));
        return PageResult.of(result, r -> new RejectView(r.getRejectRef(), uuids.get(r.getRunId()), codes.get(r.getPartnerId()),
                r.getRowNum(), r.getGtin(), r.getPartnerSku(), r.getPrimaryReasonCode(), json.readValue(r.getReasons(), REASONS),
                r.getRawRecord(), r.getResolution().dbValue(),
                r.getResolvedByRunId() == null ? null : uuids.get(r.getResolvedByRunId()), r.getResolvedAt(), r.getCreatedAt()));
    }
}
