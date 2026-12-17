package com.company.catalogsync.model;

import com.company.catalogsync.enums.ReasonCode;

/** One rule failure on one record: code, field, message for the partner and the offending value. */
public record Violation(ReasonCode code, String field, String message, String value) {

    public static Violation of(ReasonCode code, String field, String message, String value) {
        return new Violation(code, field, message, value == null ? null : abbreviate(value));
    }

    private static String abbreviate(String v) {
        return v.length() > 200 ? v.substring(0, 200) + "..." : v;
    }
}
