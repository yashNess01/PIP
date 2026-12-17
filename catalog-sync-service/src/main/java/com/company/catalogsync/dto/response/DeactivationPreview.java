package com.company.catalogsync.dto.response;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * The live products a FULL file would switch off. decidedBy: UPLOADER or ADMIN, null when no decision is needed.
 * products holds the first rows only; GET /runs/{runId}/deactivations lists all of them.
 */
public record DeactivationPreview(long total, long activeProducts, BigDecimal percent, BigDecimal guardPct, String decidedBy,
                                  Instant confirmBefore, List<DeactivationView> products) {

    public static final String UPLOADER = "UPLOADER";
    public static final String ADMIN = "ADMIN";
}
