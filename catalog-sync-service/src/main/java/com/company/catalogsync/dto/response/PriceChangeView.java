package com.company.catalogsync.dto.response;

import java.math.BigDecimal;
import java.time.Instant;

public record PriceChangeView(String runId, BigDecimal oldMrp, BigDecimal newMrp, BigDecimal oldPrice,
                              BigDecimal newPrice, Instant changedAt) {
}
