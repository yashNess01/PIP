package com.company.catalogsync.util;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.regex.Pattern;

/** Strict decimal parsing: plain digits, optional minus, at most N decimal places. No separators or symbols. */
public final class Decimals {

    private static final Pattern PRICE = Pattern.compile("-?\\d+(\\.\\d{1,2})?");
    private static final Pattern NUMBER = Pattern.compile("-?\\d+(\\.\\d{1,3})?");

    private Decimals() {
    }

    public static Optional<BigDecimal> parsePrice(String value) {
        return value != null && PRICE.matcher(value).matches() ? Optional.of(new BigDecimal(value)) : Optional.empty();
    }

    public static Optional<BigDecimal> parseNumber(String value) {
        return value != null && NUMBER.matcher(value).matches() ? Optional.of(new BigDecimal(value)) : Optional.empty();
    }
}
