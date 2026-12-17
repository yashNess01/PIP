package com.company.catalogsync.dto.request;

import com.company.catalogsync.enums.ApiAuthType;
import com.company.catalogsync.enums.ApiPagination;
import com.company.catalogsync.enums.FeedType;
import com.company.catalogsync.enums.SourceType;
import com.company.catalogsync.enums.SummaryMode;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

public record PartnerUpdateRequest(
        @Size(max = 150) String name,
        FeedType feedType,
        SourceType sourceType,
        @Size(max = 500) String apiBaseUrl,
        ApiPagination apiPagination,
        Integer apiPageSize,
        ApiAuthType apiAuthType,
        @Size(max = 200) String apiSecretRef,
        @DecimalMin("0") @DecimalMax("100") BigDecimal rejectThresholdPct,
        @DecimalMin("0") @DecimalMax("100") BigDecimal deactivationGuardPct,
        SummaryMode summaryMode,
        Boolean enabled,
        Integer version) {
}
