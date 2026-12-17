package com.company.catalogsync.repository.jdbc;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/** Small, frequent run updates and housekeeping deletes that are simpler in SQL than in JPA. */
@Repository
@RequiredArgsConstructor
public class RunJdbcRepository {

    private final JdbcTemplate jdbc;

    public void heartbeat(long runId) {
        jdbc.update("UPDATE sync_run SET heartbeat_at = UTC_TIMESTAMP(3) WHERE id = ?", runId);
    }

    public Optional<Long> findIngestedRun(long partnerId, String fileHash) {
        List<Long> ids = jdbc.queryForList("SELECT run_id FROM ingested_file WHERE partner_id = ? AND file_hash = ?",
                Long.class, partnerId, fileHash);
        return ids.stream().findFirst();
    }

    /** Remembers a processed file hash; returns false when another run recorded it first. */
    public boolean recordIngestedFile(long partnerId, String fileHash, String fileName, long runId) {
        return jdbc.update("""
                INSERT IGNORE INTO ingested_file (partner_id, file_hash, file_name, run_id) VALUES (?, ?, ?, ?)
                """, partnerId, fileHash, fileName, runId) == 1;
    }

    public void forgetIngestedFile(long runId) {
        jdbc.update("DELETE FROM ingested_file WHERE run_id = ?", runId);
    }

    public int deleteInBatches(String sql, int batchSize, Object... args) {
        int total = 0;
        Object[] params = new Object[args.length + 1];
        System.arraycopy(args, 0, params, 0, args.length);
        params[args.length] = batchSize;
        int n;
        do {
            n = jdbc.update(sql + " LIMIT ?", params);
            total += n;
        } while (n == batchSize);
        return total;
    }
}
