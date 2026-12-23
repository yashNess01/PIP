package com.company.catalogsync.ingestion;

import com.company.catalogsync.repository.jdbc.StagingJdbcRepository.StagedRow;
import com.company.catalogsync.repository.jdbc.StagingJdbcRepository.StagedKey;
import com.company.catalogsync.repository.jdbc.StagingJdbcRepository.RowToReject;
import com.company.catalogsync.repository.jdbc.RejectJdbcRepository.RejectRow;
import com.company.catalogsync.repository.jdbc.RejectJdbcRepository.RefInfo;
import com.company.catalogsync.config.CatalogSyncProperties;
import com.company.catalogsync.enums.ReasonCode;
import com.company.catalogsync.enums.Resolution;
import com.company.catalogsync.enums.StagingState;
import com.company.catalogsync.integration.parser.RecordReaderFactory;
import com.company.catalogsync.model.RawRecord;
import com.company.catalogsync.model.RecordOutcome;
import com.company.catalogsync.model.RunContext;
import com.company.catalogsync.model.Violation;
import com.company.catalogsync.repository.jdbc.RejectJdbcRepository;
import com.company.catalogsync.repository.jdbc.StagingJdbcRepository;
import com.company.catalogsync.service.RunService;
import com.company.catalogsync.validation.RuleEngine;

import lombok.RequiredArgsConstructor;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Streams the input, maps and validates every record, and writes valid records to staging_record and
 * invalid ones to rejected_record, in chunks. Memory use is bounded by the chunk size, not the file size.
 *
 * <p>Duplicates inside one input are found through the staging unique keys (run, gtin) and (run, sku):
 * an identical repeat rejects only the later row (R-DUP-IN-FILE); a repeat with different content rejects
 * every occurrence (R-DUP-CONFLICT).
 */
@Component
@RequiredArgsConstructor
public class RecordStager {

    private final RecordReaderFactory readers;
    private final RuleEngine ruleEngine;
    private final StagingJdbcRepository staging;
    private final RejectJdbcRepository rejects;
    private final RunService runService;
    private final TransactionTemplate tx;
    private final JsonMapper json;
    private final MeterRegistry metrics;
    private final CatalogSyncProperties props;

    public RunContext stage(RunContext ctx) throws IOException {
        int chunkSize = props.limits().chunkSize();
        ChunkState state = new ChunkState();
        int total = 0;
        try (RecordReaderFactory.RecordReader reader = readers.open(ctx.input().path(), ctx.input().format(),
                props.limits().maxRowBytes())) {
            List<RecordOutcome> chunk = new ArrayList<>(chunkSize);
            while (reader.hasNext()) {
                RawRecord raw = reader.next();
                total++;
                chunk.add(ruleEngine.evaluate(raw));
                if (chunk.size() == chunkSize) {
                    writeChunk(ctx, chunk, state);
                    chunk.clear();
                    runService.heartbeat(ctx);
                }
            }
            writeChunk(ctx, chunk, state);
        }
        rejectConflicts(ctx);
        rejectSkuGtinConflicts(ctx);
        ctx.counts().total = total;
        ctx.counts().rejected = rejects.count(ctx.runId());
        ctx.counts().valid = staging.countValid(ctx.runId());
        countRejectReasons(ctx);
        return ctx;
    }

    /** Refs already used in this run, so the same reject_ref cannot resolve two rows. */
    private static final class ChunkState {
        final Set<String> usedRefs = new HashSet<>();
    }

    private void writeChunk(RunContext ctx, List<RecordOutcome> chunk, ChunkState state) {
        if (chunk.isEmpty()) {
            return;
        }
        Map<String, RefInfo> refInfo = ctx.isResubmit()
                ? rejects.findRefs(chunk.stream().map(RecordOutcome::rejectRef).filter(Objects::nonNull).toList())
                : Map.of();

        List<RejectRow> rejectRows = new ArrayList<>();
        List<Candidate> candidates = new ArrayList<>();
        for (RecordOutcome o : chunk) {
            List<Violation> violations = new ArrayList<>(o.violations());
            Long previousRejectId = null;
            String ref = null;
            if (ctx.isResubmit() && o.rejectRef() != null) {
                RefInfo info = refInfo.get(o.rejectRef());
                boolean ok = info != null && info.runId() == ctx.parentRunId() && info.resolution() == Resolution.OPEN
                        && state.usedRefs.add(o.rejectRef());
                if (ok) {
                    previousRejectId = info.id();
                    ref = o.rejectRef();
                } else {
                    violations.add(Violation.of(ReasonCode.R_REJECT_REF, "reject_ref",
                            "reject_ref " + o.rejectRef() + " is unknown, from another run, used twice or already resolved",
                            o.rejectRef()));
                }
            }
            if (violations.isEmpty()) {
                candidates.add(new Candidate(o, ref, previousRejectId));
            } else {
                rejectRows.add(rejectRow(ctx, o.rowNum(), o.gtinHint(), o.skuHint(), violations, o.rawText(), previousRejectId));
            }
        }

        // Duplicate detection against this chunk and against rows staged by earlier chunks.
        Map<String, StagedKey> byGtin = new HashMap<>();
        Map<String, StagedKey> bySku = new HashMap<>();
        for (StagedKey k : staging.findByKeys(ctx.runId(),
                candidates.stream().map(c -> c.outcome.product().gtin()).toList(),
                candidates.stream().map(c -> c.outcome.product().partnerSku()).toList())) {
            byGtin.put(k.gtin(), k);
            bySku.put(k.sku(), k);
        }
        Map<Integer, StagedRow> pending = new java.util.LinkedHashMap<>();
        Set<Integer> conflictsInDb = new HashSet<>();
        for (Candidate c : candidates) {
            RecordOutcome o = c.outcome;
            String gtin = o.product().gtin();
            String sku = o.product().partnerSku();
            Set<StagedKey> matches = new LinkedHashSet<>();
            if (byGtin.containsKey(gtin)) {
                matches.add(byGtin.get(gtin));
            }
            if (bySku.containsKey(sku)) {
                matches.add(bySku.get(sku));
            }
            if (matches.isEmpty()) {
                StagedRow row = new StagedRow(o.rowNum(), gtin, sku, json.writeValueAsString(o.product()), o.recordHash(),
                        o.rawText(), c.ref, StagingState.VALID);
                pending.put(o.rowNum(), row);
                StagedKey key = new StagedKey(o.rowNum(), gtin, sku, o.recordHash(), StagingState.VALID);
                byGtin.put(gtin, key);
                bySku.put(sku, key);
                continue;
            }
            StagedKey first = matches.iterator().next();
            boolean identical = matches.size() == 1 && first.hash().equals(o.recordHash()) && first.state() == StagingState.VALID;
            if (identical) {
                rejectRows.add(rejectRow(ctx, o.rowNum(), gtin, sku, List.of(Violation.of(ReasonCode.R_DUP_IN_FILE, "gtin",
                        "gtin " + gtin + " repeats row " + first.rowNum() + " with identical content", gtin)), o.rawText(),
                        c.previousRejectId));
                continue;
            }
            for (StagedKey m : matches) {
                StagedKey conflicted = new StagedKey(m.rowNum(), m.gtin(), m.sku(), m.hash(), StagingState.CONFLICT);
                byGtin.put(m.gtin(), conflicted);
                bySku.put(m.sku(), conflicted);
                StagedRow p = pending.get(m.rowNum());
                if (p != null) {
                    pending.put(m.rowNum(), new StagedRow(p.rowNum(), p.gtin(), p.sku(), p.payloadJson(), p.hash(), p.raw(),
                            p.rejectRef(), StagingState.CONFLICT));
                } else {
                    conflictsInDb.add(m.rowNum());
                }
            }
            String others = matches.stream().map(m -> String.valueOf(m.rowNum())).reduce((a, b) -> a + ", " + b).orElse("");
            rejectRows.add(rejectRow(ctx, o.rowNum(), gtin, sku, List.of(Violation.of(ReasonCode.R_DUP_CONFLICT, "gtin",
                    "gtin " + gtin + " / partner_sku " + sku + " repeats row " + others + " with different content", gtin)),
                    o.rawText(), c.previousRejectId));
        }

        tx.executeWithoutResult(s -> {
            staging.insertBatch(ctx.runId(), new ArrayList<>(pending.values()));
            staging.markConflict(ctx.runId(), conflictsInDb);
            rejects.insertBatch(rejectRows);
        });
    }

    /** Staged rows marked CONFLICT become R-DUP-CONFLICT rejects: we cannot tell which occurrence is right. */
    private void rejectConflicts(RunContext ctx) {
        List<RowToReject> rows = staging.findConflicts(ctx.runId());
        if (rows.isEmpty()) {
            return;
        }
        moveToRejects(ctx, rows, r -> Violation.of(ReasonCode.R_DUP_CONFLICT, "gtin",
                "gtin " + r.gtin() + " / partner_sku " + r.sku() + " appears more than once with different content", r.gtin()));
    }

    private void rejectSkuGtinConflicts(RunContext ctx) {
        List<RowToReject> rows = staging.findSkuGtinConflicts(ctx.runId(), ctx.partner().id());
        if (rows.isEmpty()) {
            return;
        }
        moveToRejects(ctx, rows, r -> Violation.of(ReasonCode.R_SKU_GTIN_CONFLICT, "partner_sku",
                "partner_sku " + r.sku() + " already belongs to gtin " + r.detail() + " in the catalog", r.sku()));
    }

    private void moveToRejects(RunContext ctx, List<RowToReject> rows, java.util.function.Function<RowToReject, Violation> reason) {
        Map<String, RefInfo> refs = rejects.findRefs(rows.stream().map(RowToReject::rejectRef).filter(Objects::nonNull).toList());
        List<RejectRow> rejectRows = new ArrayList<>();
        for (RowToReject r : rows) {
            RefInfo info = r.rejectRef() == null ? null : refs.get(r.rejectRef());
            rejectRows.add(rejectRow(ctx, r.rowNum(), r.gtin(), r.sku(), List.of(reason.apply(r)), r.raw(),
                    info == null ? null : info.id()));
        }
        // One short transaction per slice: a big file can have many conflicting rows.
        for (int from = 0; from < rows.size(); from += MOVE_SLICE) {
            int to = Math.min(from + MOVE_SLICE, rows.size());
            List<RejectRow> rejectSlice = rejectRows.subList(from, to);
            List<Integer> rowNums = rows.subList(from, to).stream().map(RowToReject::rowNum).toList();
            tx.executeWithoutResult(s -> {
                rejects.insertBatch(rejectSlice);
                staging.deleteRows(ctx.runId(), rowNums);
            });
            runService.heartbeat(ctx);
        }
    }

    private static final int MOVE_SLICE = 1000;

    private RejectRow rejectRow(RunContext ctx, int rowNum, String gtin, String sku, List<Violation> violations,
                                String raw, Long previousRejectId) {
        List<Map<String, String>> reasons = violations.stream().map(v -> {
            Map<String, String> m = new java.util.LinkedHashMap<>();
            m.put("code", v.code().code());
            m.put("field", v.field());
            m.put("message", v.message());
            m.put("value", v.value());
            return m;
        }).toList();
        return new RejectRow(UUID.randomUUID().toString(), ctx.runId(), ctx.partner().id(), rowNum, gtin, sku,
                violations.getFirst().code().code(), json.writeValueAsString(reasons), raw == null ? "" : raw,
                previousRejectId);
    }

    private void countRejectReasons(RunContext ctx) {
        if (ctx.counts().rejected == 0) {
            return;
        }
        for (var r : rejects.topReasons(ctx.runId(), 50)) {
            metrics.counter("catalog_sync_rejects_total", "partner", ctx.partner().code(), "reason_code", r.code())
                    .increment(r.count());
        }
    }

    private record Candidate(RecordOutcome outcome, String ref, Long previousRejectId) {
    }
}
