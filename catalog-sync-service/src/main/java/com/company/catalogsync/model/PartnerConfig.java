package com.company.catalogsync.model;

import com.company.catalogsync.enums.ApiAuthType;
import com.company.catalogsync.enums.ApiPagination;
import com.company.catalogsync.enums.FeedType;
import com.company.catalogsync.enums.SourceType;
import com.company.catalogsync.enums.SummaryMode;

import java.math.BigDecimal;

/** Immutable snapshot of a partner's configuration taken when a run starts. */
public record PartnerConfig(Long id, String code, String name, FeedType feedType, SourceType sourceType,
                            String apiBaseUrl, ApiPagination apiPagination, int apiPageSize,
                            ApiAuthType apiAuthType, String apiSecretRef, BigDecimal rejectThresholdPct,
                            BigDecimal deactivationGuardPct, SummaryMode summaryMode, boolean enabled) {
}
