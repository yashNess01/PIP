package com.company.catalogsync.validation;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Set;

/**
 * Configurable lists and limits used by the record rules (from catalog-sync.validation.* and the market).
 * Lists are configuration, not code, so a GST change needs no release.
 */
public record ValidationSettings(Set<String> categories, Set<BigDecimal> gstRates, BigDecimal maxPrice,
                                 Set<String> units, String currency, LocalDate earliestDate, int maxDaysAhead,
                                 ZoneId zone) {

    public ValidationSettings {
        categories = Set.copyOf(categories);
        gstRates = gstRates.stream().map(BigDecimal::stripTrailingZeros).collect(java.util.stream.Collectors.toUnmodifiableSet());
        units = Set.copyOf(units);
    }

    /** Settings without date limits overrides: 2000-01-01, 365 days ahead, IST. */
    public ValidationSettings(Set<String> categories, Set<BigDecimal> gstRates, BigDecimal maxPrice,
                              Set<String> units, String currency) {
        this(categories, gstRates, maxPrice, units, currency, LocalDate.of(2000, 1, 1), 365, ZoneId.of("Asia/Kolkata"));
    }

    public boolean isGstRateAllowed(BigDecimal rate) {
        return gstRates.contains(rate.stripTrailingZeros());
    }
}
