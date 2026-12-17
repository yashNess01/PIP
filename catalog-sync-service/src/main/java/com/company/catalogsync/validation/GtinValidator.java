package com.company.catalogsync.validation;

import java.util.regex.Pattern;

/**
 * GTIN checks (Appendix C of the design). The catalog accepts exactly one GTIN form: GTIN-12, twelve digits
 * (0-9 only), stored as sent. The last digit is the GS1 mod-10 check digit.
 */
public final class GtinValidator {

    public static final int LENGTH = 12;
    private static final Pattern FORMAT = Pattern.compile("\\d{12}");

    private GtinValidator() {
    }

    /** Exactly 12 characters, each 0-9 (no spaces, signs, letters or other lengths). */
    public static boolean hasValidFormat(String gtin) {
        return gtin != null && FORMAT.matcher(gtin).matches();
    }

    /** Expected GS1 check digit for a 12-digit GTIN: digits 1, 3, 5 ... 11 weigh 3, digits 2, 4 ... 10 weigh 1. */
    public static int expectedCheckDigit(String gtin) {
        int sum = 0;
        for (int i = 0; i < LENGTH - 1; i++) {
            int digit = gtin.charAt(i) - '0';
            sum += (i % 2 == 0) ? digit * 3 : digit;
        }
        return (10 - (sum % 10)) % 10;
    }

    public static boolean hasValidCheckDigit(String gtin) {
        return hasValidFormat(gtin) && expectedCheckDigit(gtin) == gtin.charAt(LENGTH - 1) - '0';
    }

    /**
     * All zeros, or a GS1 restricted-circulation number that is not globally unique: first digit 2
     * (variable measure / in-store) or 4 (in-store use).
     */
    public static boolean isRestricted(String gtin) {
        if (gtin.chars().allMatch(c -> c == '0')) {
            return true;
        }
        char first = gtin.charAt(0);
        return first == '2' || first == '4';
    }
}
