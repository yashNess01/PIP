package com.company.catalogsync.repository.jdbc;

import com.company.catalogsync.enums.Resolution;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.sql.Types;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Bulk access to rejected_record. All write SQL for this table is in this class. */
@Repository
@RequiredArgsConstructor
public class RejectJdbcRepository {

    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate named;
    private final JsonMapper json;

    public record RejectRow(String rejectRef, long runId, long partnerId, int rowNum, String gtin, String sku,
                            String primaryCode, String reasonsJson, String raw, Long previousRejectId) {
    }

    public record RefInfo(long id, long runId, Resolution resolution) {
    }

    public record ReasonCount(String code, long count) {
    }

    public void insertBatch(List<RejectRow> rows) {
        if (rows.isEmpty()) {
            return;
        }
        jdbc.batchUpdate("""
                INSERT INTO rejected_record (reject_ref, run_id, partner_id, row_num, gtin, partner_sku,
                                             primary_reason_code, reasons, raw_record, previous_reject_id)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, rows, 500, (ps, r) -> {
            ps.setString(1, r.rejectRef());
            ps.setLong(2, r.runId());
            ps.setLong(3, r.partnerId());
            ps.setInt(4, r.rowNum());
            ps.setString(5, truncate(r.gtin(), 20));
            ps.setString(6, truncate(r.sku(), 64));
            ps.setString(7, r.primaryCode());
            ps.setString(8, r.reasonsJson());
            ps.setString(9, r.raw());
            if (r.previousRejectId() == null) {
                ps.setNull(10, Types.BIGINT);
            } else {
                ps.setLong(10, r.previousRejectId());
            }
        });
    }

    public int count(long runId) {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM rejected_record WHERE run_id = ?", Integer.class, runId);
        return n == null ? 0 : n;
    }

    public Map<String, RefInfo> findRefs(Collection<String> refs) {
        Map<String, RefInfo> result = new HashMap<>();
        if (refs.isEmpty()) {
            return result;
        }
        named.query("SELECT reject_ref, id, run_id, resolution FROM rejected_record WHERE reject_ref IN (:refs)",
                new MapSqlParameterSource("refs", refs),
                rs -> {
                    result.put(rs.getString(1), new RefInfo(rs.getLong(2), rs.getLong(3), Resolution.fromDb(rs.getString(4))));
                });
        return result;
    }

    /**
     * Marks the rejects referenced by staged rows (row range of one promotion chunk) as resolved by the run,
     * then resolves their earlier attempts in the chain. Returns the number of rejects resolved directly.
     */
    public int resolveByStaged(long runId, int fromRow, int toRow) {
        int n = jdbc.update("""
                UPDATE rejected_record r
                JOIN staging_record s ON s.reject_ref = r.reject_ref
                SET r.resolution = ?, r.resolved_by_run_id = ?, r.resolved_at = UTC_TIMESTAMP(3)
                WHERE s.run_id = ? AND s.row_num BETWEEN ? AND ? AND r.resolution = ?
                """, Resolution.RESOLVED.dbValue(), runId, runId, fromRow, toRow, Resolution.OPEN.dbValue());
        int chained;
        do {
            chained = jdbc.update("""
                    UPDATE rejected_record p
                    JOIN rejected_record c ON c.previous_reject_id = p.id
                    SET p.resolution = ?, p.resolved_by_run_id = ?, p.resolved_at = UTC_TIMESTAMP(3)
                    WHERE c.resolved_by_run_id = ? AND c.resolution = ? AND p.resolution = ?
                    """, Resolution.RESOLVED.dbValue(), runId, runId, Resolution.RESOLVED.dbValue(), Resolution.OPEN.dbValue());
        } while (chained > 0);
        return n;
    }

    /**
     * Most frequent reason codes of a run, counting every reason of every row. Counted in Java while the rows stream
     * past (only the counts stay in memory, so this works for a 1,000,000-row run too) instead of with JSON_TABLE,
     * so the query also runs on MySQL 5.7.
     */
    public List<ReasonCount> topReasons(long runId, int limit) {
        Map<String, Long> counts = new HashMap<>();
        jdbc.query("SELECT reasons FROM rejected_record WHERE run_id = ?", rs -> {
            JsonNode reasons = json.readTree(rs.getString(1));
            for (JsonNode reason : reasons) {
                String code = reason.path("code").asString(null);
                if (code != null) {
                    counts.merge(code, 1L, Long::sum);
                }
            }
        }, runId);
        return counts.entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue(Comparator.reverseOrder()).thenComparing(Map.Entry.comparingByKey()))
                .limit(limit)
                .map(e -> new ReasonCount(e.getKey(), e.getValue()))
                .toList();
    }

    /**
     * For each reason code, the number of rejected rows that have it (a row counts once per code), in the order the
     * codes first appear in the file. Streams the rows, so only the counts are kept in memory.
     */
    public Map<String, Integer> rowsPerReason(long runId) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        jdbc.query("SELECT primary_reason_code, reasons FROM rejected_record WHERE run_id = ? ORDER BY row_num", rs -> {
            Set<String> codes = new LinkedHashSet<>();
            for (JsonNode reason : json.readTree(rs.getString(2))) {
                String code = reason.path("code").asString(null);
                if (code != null) {
                    codes.add(code);
                }
            }
            if (codes.isEmpty()) {
                codes.add(rs.getString(1));
            }
            codes.forEach(c -> counts.merge(c, 1, Integer::sum));
        }, runId);
        return counts;
    }

    public Map<Resolution, Long> resolutionCounts(long runId) {
        Map<Resolution, Long> result = new HashMap<>();
        jdbc.query("SELECT resolution, COUNT(*) FROM rejected_record WHERE run_id = ? GROUP BY resolution",
                rs -> {
                    result.put(Resolution.fromDb(rs.getString(1)), rs.getLong(2));
                }, runId);
        return result;
    }

    private static String truncate(String v, int max) {
        return v == null || v.length() <= max ? v : v.substring(0, max);
    }
}
