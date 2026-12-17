package com.company.catalogsync.dto.response;

import java.math.BigDecimal;

public record PartnerView(String code, String name, String feedType, String sourceType,
                          String apiBaseUrl, String apiPagination, int apiPageSize, String apiAuthType,
                          String apiSecretRef, BigDecimal rejectThresholdPct, BigDecimal deactivationGuardPct,
                          String summaryMode, boolean enabled, int version) {
}
