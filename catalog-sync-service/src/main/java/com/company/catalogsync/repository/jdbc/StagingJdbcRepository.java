package com.company.catalogsync.repository.jdbc;

import com.company.catalogsync.enums.StagingState;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;

/** Bulk access to staging_record. All SQL for this table is in this class. */
@Repository
@RequiredArgsConstructor
public class StagingJdbcRepository {

    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate named;

    public record StagedRow(int rowNum, String gtin, String sku, String payloadJson, String hash, String raw,
                            String rejectRef, StagingState state) {
    }

    public record StagedKey(int rowNum, String gtin, String sku, String hash, StagingState state) {
    }

    public void insertBatch(long runId, List<StagedRow> rows) {
        if (rows.isEmpty()) {
            return;
        }
        jdbc.batchUpdate("""
                INSERT INTO staging_record (run_id, row_num, gtin, partner_sku, payload, record_hash, raw_record, reject_ref, state)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, rows, 500, (ps, r) -> {
            ps.setLong(1, runId);
            ps.setInt(2, r.rowNum());
            ps.setString(3, r.gtin());
            ps.setString(4, r.sku());
            ps.setString(5, r.payloadJson());
            ps.setString(6, r.hash());
            ps.setString(7, r.raw());
            ps.setString(8, r.rejectRef());
            ps.setString(9, r.state().dbValue());
        });
    }

    /** Already staged rows of this run that share a GTIN or SKU with the given values. */
    public List<StagedKey> findByKeys(long runId, Collection<String> gtins, Collection<String> skus) {
        if (gtins.isEmpty() && skus.isEmpty()) {
            return List.of();
        }
        MapSqlParameterSource p = new MapSqlParameterSource("runId", runId)
                .addValue("gtins", gtins.isEmpty() ? List.of("") : gtins)
                .addValue("skus", skus.isEmpty() ? List.of("") : skus);
        // Two index lookups joined with UNION, not "gtin IN (...) OR partner_sku IN (...)": with OR, MySQL reads every
        // row already staged for the run, once per chunk, which makes a 1,000,000-row file take hours.
        return named.query("""
                SELECT row_num, gtin, partner_sku, record_hash, state FROM staging_record
                WHERE run_id = :runId AND gtin IN (:gtins)
                UNION
                SELECT row_num, gtin, partner_sku, record_hash, state FROM staging_record
                WHERE run_id = :runId AND partner_sku IN (:skus)
                """, p, (rs, i) -> new StagedKey(rs.getInt(1), rs.getString(2), rs.getString(3), rs.getString(4),
                StagingState.fromDb(rs.getString(5))));
    }

    public void markConflict(long runId, Collection<Integer> rowNums) {
        if (rowNums.isEmpty()) {
            return;
        }
        named.update("UPDATE staging_record SET state = :state WHERE run_id = :runId AND row_num IN (:rows)",
                new MapSqlParameterSource("runId", runId).addValue("rows", rowNums)
                        .addValue("state", StagingState.CONFLICT.dbValue()));
    }

    public record RowToReject(int rowNum, String gtin, String sku, String raw, String rejectRef, String detail) {
    }

    public List<RowToReject> findConflicts(long runId) {
        return jdbc.query("""
                SELECT row_num, gtin, partner_sku, raw_record, reject_ref FROM staging_record
                WHERE run_id = ? AND state = ? ORDER BY row_num
                """, (rs, i) -> new RowToReject(rs.getInt(1), rs.getString(2), rs.getString(3), rs.getString(4),
                rs.getString(5), null), runId, StagingState.CONFLICT.dbValue());
    }

    /** Staged rows whose SKU already belongs to a different GTIN of the same partner in the catalog. */
    public List<RowToReject> findSkuGtinConflicts(long runId, long partnerId) {
        return jdbc.query("""
                SELECT s.row_num, s.gtin, s.partner_sku, s.raw_record, s.reject_ref, p.gtin
                FROM staging_record s
                JOIN product p ON p.partner_id = ? AND p.partner_sku = s.partner_sku AND p.gtin <> s.gtin
                WHERE s.run_id = ? AND s.state = ?
                  AND NOT EXISTS (SELECT 1 FROM staging_record s2
                                  WHERE s2.run_id = s.run_id AND s2.gtin = p.gtin AND s2.partner_sku <> s.partner_sku)
                ORDER BY s.row_num
                """, (rs, i) -> new RowToReject(rs.getInt(1), rs.getString(2), rs.getString(3), rs.getString(4),
                rs.getString(5), rs.getString(6)), partnerId, runId, StagingState.VALID.dbValue());
    }

    public void deleteRows(long runId, Collection<Integer> rowNums) {
        if (rowNums.isEmpty()) {
            return;
        }
        named.update("DELETE FROM staging_record WHERE run_id = :runId AND row_num IN (:rows)",
                new MapSqlParameterSource("runId", runId).addValue("rows", rowNums));
    }

    public int countValid(long runId) {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM staging_record WHERE run_id = ? AND state = ?",
                Integer.class, runId, StagingState.VALID.dbValue());
        return n == null ? 0 : n;
    }

    /** Active products of the partner that this run's input does not contain. */
    public long countActiveNotInRun(long runId, long partnerId) {
        Long n = jdbc.queryForObject("""
                SELECT COUNT(*) FROM product p
                WHERE p.partner_id = ? AND p.status = 'ACTIVE'
                  AND NOT EXISTS (SELECT 1 FROM staging_record s WHERE s.run_id = ? AND s.gtin = p.gtin AND s.state = ?)
                """, Long.class, partnerId, runId, StagingState.VALID.dbValue());
        return n == null ? 0 : n;
    }

    /** rowRejected: the product is in the file, but its row was rejected (matched by GTIN or SKU). */
    public record MissingProduct(String gtin, String sku, String name, boolean rowRejected) {
    }

    /** The products counted by {@link #countActiveNotInRun}, oldest first. */
    public List<MissingProduct> findActiveNotInRun(long runId, long partnerId, long offset, int limit) {
        return jdbc.query("""
                SELECT p.gtin, p.partner_sku, p.name,
                       EXISTS (SELECT 1 FROM rejected_record r
                               WHERE r.run_id = ? AND (r.gtin = p.gtin OR r.partner_sku = p.partner_sku)) AS row_rejected
                FROM product p
                WHERE p.partner_id = ? AND p.status = 'ACTIVE'
                  AND NOT EXISTS (SELECT 1 FROM staging_record s WHERE s.run_id = ? AND s.gtin = p.gtin AND s.state = ?)
                ORDER BY p.id LIMIT ? OFFSET ?
                """, (rs, i) -> new MissingProduct(rs.getString(1), rs.getString(2), rs.getString(3), rs.getBoolean(4)),
                runId, partnerId, runId, StagingState.VALID.dbValue(), limit, offset);
    }

    public record StagedPayload(int rowNum, String payloadJson, String hash, String rejectRef) {
    }

    public List<StagedPayload> pageValid(long runId, int afterRowNum, int limit) {
        return jdbc.query("""
                SELECT row_num, payload, record_hash, reject_ref FROM staging_record
                WHERE run_id = ? AND state = ? AND row_num > ? ORDER BY row_num LIMIT ?
                """, (rs, i) -> new StagedPayload(rs.getInt(1), rs.getString(2), rs.getString(3), rs.getString(4)),
                runId, StagingState.VALID.dbValue(), afterRowNum, limit);
    }

    /**
     * Removes the run's staged rows in slices of DELETE_SLICE, each its own short statement, so a 1,000,000-row run
     * does not hold one huge transaction (undo log, locks, replication lag).
     */
    public int deleteRun(long runId) {
        int total = 0;
        int n;
        do {
            n = jdbc.update("DELETE FROM staging_record WHERE run_id = ? ORDER BY row_num LIMIT " + DELETE_SLICE, runId);
            total += n;
        } while (n == DELETE_SLICE);
        return total;
    }

    static final int DELETE_SLICE = 10_000;
}
