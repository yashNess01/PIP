package com.company.catalogsync.model;

import java.util.Map;

/**
 * A row as read from the input, before validation.
 *
 * @param rowNum   spreadsheet row number (header = row 1) or item number for API pages
 * @param values   column (template field) name to raw value; empty when the row is malformed
 * @param rawText  the row exactly as received (CSV line(s) or JSON object)
 * @param malformedReason non-null when the row could not be parsed
 */
public record RawRecord(int rowNum, Map<String, String> values, String rawText, String malformedReason) {

    public static RawRecord ok(int rowNum, Map<String, String> values, String rawText) {
        return new RawRecord(rowNum, values, rawText, null);
    }

    public static RawRecord malformed(int rowNum, String rawText, String reason) {
        return new RawRecord(rowNum, Map.of(), rawText, reason);
    }

    public boolean isMalformed() {
        return malformedReason != null;
    }
}
