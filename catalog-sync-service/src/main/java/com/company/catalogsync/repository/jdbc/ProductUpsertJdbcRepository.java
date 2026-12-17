package com.company.catalogsync.repository.jdbc;

import com.company.catalogsync.enums.ProductStatus;
import com.company.catalogsync.model.CanonicalProduct;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Types;
import java.time.LocalDate;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Bulk upsert of products during promotion. All write SQL for the product table is in this class. */
@Repository
@RequiredArgsConstructor
public class ProductUpsertJdbcRepository {

    public static final String NOT_IN_FEED = "NOT_IN_FEED";
    public static final String DISCONTINUED_BY_PARTNER = "DISCONTINUED_BY_PARTNER";

    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate named;

    public record ExistingProduct(long id, String gtin, String hash, BigDecimal mrp, BigDecimal price,
                                  ProductStatus status, int version) {
    }

    public record ProductUpdate(CanonicalProduct product, String hash, ExistingProduct existing) {
    }

    public record PriceChange(long productId, BigDecimal oldMrp, BigDecimal newMrp, BigDecimal oldPrice, BigDecimal newPrice) {
    }

    public Map<String, ExistingProduct> findExisting(long partnerId, Collection<String> gtins) {
        Map<String, ExistingProduct> result = new HashMap<>();
        if (gtins.isEmpty()) {
            return result;
        }
        named.query("""
                SELECT id, gtin, record_hash, mrp, price, status, version FROM product
                WHERE partner_id = :partnerId AND gtin IN (:gtins)
                """, new MapSqlParameterSource("partnerId", partnerId).addValue("gtins", gtins), rs -> {
            ExistingProduct e = new ExistingProduct(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getBigDecimal(4),
                    rs.getBigDecimal(5), ProductStatus.fromDb(rs.getString(6)), rs.getInt(7));
            result.put(e.gtin(), e);
        });
        return result;
    }

    public void insertBatch(long partnerId, long runId, List<ProductUpdate> rows) {
        if (rows.isEmpty()) {
            return;
        }
        jdbc.batchUpdate("""
                INSERT INTO product (public_id, partner_id, gtin, partner_sku, name, brand, category, description, mrp, price,
                                     currency, gst_rate, hsn_code, unit_of_measure, net_quantity, image_url, launch_date,
                                     discontinue_date, status, inactive_reason, deactivated_at, record_hash, first_seen_run_id, last_seen_run_id, last_changed_run_id)
                VALUES (UUID(), ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?,
                        IF(? = 'DISCONTINUED', UTC_TIMESTAMP(3), NULL), ?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE last_seen_run_id = ?
                """, rows, 500, (ps, u) -> {
            CanonicalProduct p = u.product();
            int i = 1;
            ps.setLong(i++, partnerId);
            i = setProductColumns(ps, i, p);
            String status = p.status().dbValue();
            ps.setString(i++, status);
            ps.setString(i++, p.status() == ProductStatus.DISCONTINUED ? DISCONTINUED_BY_PARTNER : null);
            ps.setString(i++, status);
            ps.setString(i++, u.hash());
            ps.setLong(i++, runId);
            ps.setLong(i++, runId);
            ps.setLong(i++, runId);
            ps.setLong(i, runId);       // ON DUPLICATE KEY UPDATE last_seen_run_id (no row alias: runs on MySQL 5.7 too)
        });
    }

    /** Updates changed products with an optimistic version check. Returns the number of rows that matched. */
    public int updateBatch(long runId, List<ProductUpdate> rows) {
        if (rows.isEmpty()) {
            return 0;
        }
        int[][] counts = jdbc.batchUpdate("""
                UPDATE product SET partner_sku = ?, name = ?, brand = ?, category = ?, description = ?, mrp = ?, price = ?,
                       currency = ?, gst_rate = ?, hsn_code = ?, unit_of_measure = ?, net_quantity = ?, image_url = ?,
                       launch_date = ?, discontinue_date = ?, status = ?, inactive_reason = ?, deactivated_at = IF(? = 'DISCONTINUED', COALESCE(deactivated_at, UTC_TIMESTAMP(3)), NULL),
                       record_hash = ?, last_seen_run_id = ?, last_changed_run_id = ?, version = version + 1
                WHERE id = ? AND version = ?
                """, rows, 500, (ps, u) -> {
            CanonicalProduct p = u.product();
            int i = 1;
            ps.setString(i++, p.partnerSku());
            ps.setString(i++, p.name());
            ps.setString(i++, p.brand());
            ps.setString(i++, p.category());
            ps.setString(i++, p.description());
            ps.setBigDecimal(i++, p.mrp());
            ps.setBigDecimal(i++, p.price());
            ps.setString(i++, p.currency());
            setDecimal(ps, i++, p.gstRate());
            ps.setString(i++, p.hsnCode());
            ps.setString(i++, p.unitOfMeasure());
            setDecimal(ps, i++, p.netQuantity());
            ps.setString(i++, p.imageUrl());
            setDate(ps, i++, p.launchDate());
            setDate(ps, i++, p.discontinueDate());
            String status = p.status().dbValue();
            ps.setString(i++, status);
            ps.setString(i++, p.status() == ProductStatus.DISCONTINUED ? DISCONTINUED_BY_PARTNER : null);
            ps.setString(i++, status);
            ps.setString(i++, u.hash());
            ps.setLong(i++, runId);
            ps.setLong(i++, runId);
            ps.setLong(i++, u.existing().id());
            ps.setInt(i, u.existing().version());
        });
        int matched = 0;
        for (int[] batch : counts) {
            for (int c : batch) {
                matched += (c > 0 || c == java.sql.Statement.SUCCESS_NO_INFO) ? 1 : 0;
            }
        }
        return matched;
    }

    public void touchBatch(long runId, Collection<Long> ids) {
        if (ids.isEmpty()) {
            return;
        }
        named.update("UPDATE product SET last_seen_run_id = :runId WHERE id IN (:ids)",
                new MapSqlParameterSource("runId", runId).addValue("ids", ids));
    }

    public void insertPriceHistory(long runId, List<PriceChange> changes) {
        if (changes.isEmpty()) {
            return;
        }
        jdbc.batchUpdate("""
                INSERT INTO product_price_history (product_id, run_id, old_mrp, new_mrp, old_price, new_price, changed_at)
                VALUES (?, ?, ?, ?, ?, ?, UTC_TIMESTAMP(3))
                """, changes, 500, (ps, c) -> {
            ps.setLong(1, c.productId());
            ps.setLong(2, runId);
            setDecimal(ps, 3, c.oldMrp());
            ps.setBigDecimal(4, c.newMrp());
            setDecimal(ps, 5, c.oldPrice());
            ps.setBigDecimal(6, c.newPrice());
        });
    }

    public long countActive(long partnerId) {
        Long n = jdbc.queryForObject("SELECT COUNT(*) FROM product WHERE partner_id = ? AND status = 'ACTIVE'", Long.class, partnerId);
        return n == null ? 0 : n;
    }

    /** FULL feeds: active products not seen in this run become INACTIVE (NOT_IN_FEED). */
    public int deactivateNotSeen(long partnerId, long runId) {
        return jdbc.update("""
                UPDATE product SET status = 'INACTIVE', inactive_reason = ?, deactivated_at = UTC_TIMESTAMP(3),
                       last_changed_run_id = ?, version = version + 1
                WHERE partner_id = ? AND status = 'ACTIVE' AND last_seen_run_id <> ?
                """, NOT_IN_FEED, runId, partnerId, runId);
    }

    private static int setProductColumns(PreparedStatement ps, int i, CanonicalProduct p) throws SQLException {
        ps.setString(i++, p.gtin());
        ps.setString(i++, p.partnerSku());
        ps.setString(i++, p.name());
        ps.setString(i++, p.brand());
        ps.setString(i++, p.category());
        ps.setString(i++, p.description());
        ps.setBigDecimal(i++, p.mrp());
        ps.setBigDecimal(i++, p.price());
        ps.setString(i++, p.currency());
        setDecimal(ps, i++, p.gstRate());
        ps.setString(i++, p.hsnCode());
        ps.setString(i++, p.unitOfMeasure());
        setDecimal(ps, i++, p.netQuantity());
        ps.setString(i++, p.imageUrl());
        setDate(ps, i++, p.launchDate());
        setDate(ps, i++, p.discontinueDate());
        return i;
    }

    private static void setDate(PreparedStatement ps, int i, LocalDate v) throws SQLException {
        if (v == null) {
            ps.setNull(i, Types.DATE);
        } else {
            ps.setObject(i, v);
        }
    }

    private static void setDecimal(PreparedStatement ps, int i, BigDecimal v) throws SQLException {
        if (v == null) {
            ps.setNull(i, Types.DECIMAL);
        } else {
            ps.setBigDecimal(i, v);
        }
    }
}
