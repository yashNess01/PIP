package com.company.catalogsync.enums;

/**
 * Stable reason codes. The texts partners see live in the reason_code table
 * (db/migration/V3__seed_reason_codes.sql and later migrations); a test checks both lists match.
 * To add or rename a code, change it here and add a new migration.
 */
public enum ReasonCode {
    // File-level
    F_EMPTY("F-EMPTY", RuleLevel.FILE),
    F_TYPE("F-TYPE", RuleLevel.FILE),
    F_SIZE("F-SIZE", RuleLevel.FILE),
    F_ROWS("F-ROWS", RuleLevel.FILE),
    F_ENCODING("F-ENCODING", RuleLevel.FILE),
    F_HEADER("F-HEADER", RuleLevel.FILE),
    F_DUPLICATE("F-DUPLICATE", RuleLevel.FILE),
    F_PARTNER("F-PARTNER", RuleLevel.FILE),
    F_THRESHOLD("F-THRESHOLD", RuleLevel.FILE),
    F_DEACT_GUARD("F-DEACT-GUARD", RuleLevel.FILE),
    /** Like F_DEACT_GUARD, but for an upload within uploads.confirm-max-pct: the uploader decides, not an admin. */
    F_DEACT_CONFIRM("F-DEACT-CONFIRM", RuleLevel.FILE),
    F_SOURCE_UNAVAILABLE("F-SOURCE-UNAVAILABLE", RuleLevel.FILE),
    F_RESUBMIT_PARENT("F-RESUBMIT-PARENT", RuleLevel.FILE),
    // Record-level
    R_MALFORMED("R-MALFORMED", RuleLevel.RECORD),
    R_REQUIRED("R-REQUIRED", RuleLevel.RECORD),
    R_GTIN_FORMAT("R-GTIN-FORMAT", RuleLevel.RECORD),
    R_GTIN_CHECKDIGIT("R-GTIN-CHECKDIGIT", RuleLevel.RECORD),
    R_GTIN_RESTRICTED("R-GTIN-RESTRICTED", RuleLevel.RECORD),
    R_SKU_FORMAT("R-SKU-FORMAT", RuleLevel.RECORD),
    R_NAME_LENGTH("R-NAME-LENGTH", RuleLevel.RECORD),
    R_FIELD_LENGTH("R-FIELD-LENGTH", RuleLevel.RECORD),
    R_PRICE_FORMAT("R-PRICE-FORMAT", RuleLevel.RECORD),
    R_PRICE_NONPOSITIVE("R-PRICE-NONPOSITIVE", RuleLevel.RECORD),
    R_PRICE_RANGE("R-PRICE-RANGE", RuleLevel.RECORD),
    R_PRICE_ABOVE_MRP("R-PRICE-ABOVE-MRP", RuleLevel.RECORD),
    R_CURRENCY("R-CURRENCY", RuleLevel.RECORD),
    R_CATEGORY("R-CATEGORY", RuleLevel.RECORD),
    R_GST_RATE("R-GST-RATE", RuleLevel.RECORD),
    R_HSN_FORMAT("R-HSN-FORMAT", RuleLevel.RECORD),
    R_URL("R-URL", RuleLevel.RECORD),
    R_STATUS("R-STATUS", RuleLevel.RECORD),
    R_UNIT_OF_MEASURE("R-UNIT-OF-MEASURE", RuleLevel.RECORD),
    R_DATE_FORMAT("R-DATE-FORMAT", RuleLevel.RECORD),
    R_DATE_RANGE("R-DATE-RANGE", RuleLevel.RECORD),
    R_DATE_ORDER("R-DATE-ORDER", RuleLevel.RECORD),
    R_DUP_IN_FILE("R-DUP-IN-FILE", RuleLevel.RECORD),
    R_DUP_CONFLICT("R-DUP-CONFLICT", RuleLevel.RECORD),
    R_SKU_GTIN_CONFLICT("R-SKU-GTIN-CONFLICT", RuleLevel.RECORD),
    R_REJECT_REF("R-REJECT-REF", RuleLevel.RECORD);

    private final String code;
    private final RuleLevel level;

    ReasonCode(String code, RuleLevel level) {
        this.code = code;
        this.level = level;
    }

    public String code() {
        return code;
    }

    public RuleLevel level() {
        return level;
    }

    public static ReasonCode fromCode(String code) {
        for (ReasonCode rc : values()) {
            if (rc.code.equals(code)) {
                return rc;
            }
        }
        throw new IllegalArgumentException("Unknown reason code: " + code);
    }
}
