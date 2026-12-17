package com.company.catalogsync.dto.request;

import com.company.catalogsync.enums.ApiAuthType;
import com.company.catalogsync.enums.ApiPagination;
import com.company.catalogsync.enums.FeedType;
import com.company.catalogsync.enums.SourceType;
import com.company.catalogsync.enums.SummaryMode;

import java.math.BigDecimal;
import java.util.List;

public record PartnerCreate(String code, String name, FeedType feedType, SourceType sourceType,
                            String apiBaseUrl, ApiPagination apiPagination, Integer apiPageSize, ApiAuthType apiAuthType,
                            String apiSecretRef, BigDecimal rejectThresholdPct, BigDecimal deactivationGuardPct,
                            SummaryMode summaryMode, Boolean enabled, List<ContactCreate> contacts) {
}
