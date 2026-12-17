package com.company.catalogsync.dto.request;

import com.company.catalogsync.enums.ApiAuthType;
import com.company.catalogsync.enums.ApiPagination;
import com.company.catalogsync.enums.FeedType;
import com.company.catalogsync.enums.SourceType;
import com.company.catalogsync.enums.SummaryMode;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.List;

/**
 * Body of POST /api/v1/partners. The api* fields are for sourceType API only: required there (apiSecretRef only
 * when apiAuthType is not NONE) and refused for every other source. Omitted optional fields take the table defaults.
 */
public record PartnerCreateRequest(
        @Schema(description = "Unique partner code: upper-case letters, digits and _, starting with a letter", example = "ZUDIO")
        @NotBlank @Pattern(regexp = "[A-Z][A-Z0-9_]{1,39}", message = "must be 2-40 characters: A-Z, 0-9 and _, starting with a letter")
        String code,
        @Schema(example = "Zudio Retail") @NotBlank @Size(max = 150) String name,
        @Schema(description = "FULL: every file is the whole catalog (missing products are deactivated); PARTIAL: only new or changed products, the rest stay as they are")
        @NotNull(message = "is required: FULL or PARTIAL") FeedType feedType,
        @Schema(description = "API is pulled on the nightly schedule; S3 and FOLDER are picked up; UPLOAD only through the REST upload")
        @NotNull(message = "is required: API, S3, FOLDER or UPLOAD") SourceType sourceType,
        @Schema(description = "API only", example = "https://partner.example/api") @Size(max = 500) String apiBaseUrl,
        @Schema(description = "API only") ApiPagination apiPagination,
        @Schema(description = "API only; default 500") @Min(1) @Max(10000) Integer apiPageSize,
        @Schema(description = "API only") ApiAuthType apiAuthType,
        @Schema(description = "API only: name of the secret holding the partner's key (never the key itself)",
                example = "catalog-sync/partners/ZUDIO") @Size(max = 200) String apiSecretRef,
        @Schema(description = "Default 25") @DecimalMin("0") @DecimalMax("100") BigDecimal rejectThresholdPct,
        @Schema(description = "Default 20") @DecimalMin("0") @DecimalMax("100") BigDecimal deactivationGuardPct,
        @Schema(description = "Default EVERY_RUN") SummaryMode summaryMode,
        @Schema(description = "Default true") Boolean enabled,
        @Schema(description = "Optional supplier contacts for run summaries and failure notices")
        @Size(max = 20) List<@Valid ContactRequest> contacts) {
}
