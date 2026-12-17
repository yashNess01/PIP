package com.company.catalogsync.enums;

/** When a partner receives the run summary email. Stored values: see V2__enum_check_constraints.sql. */
public enum SummaryMode implements DbEnum {
    EVERY_RUN("EVERY_RUN"),
    REJECTS_ONLY("REJECTS_ONLY"),
    OFF("OFF");

    private final String dbValue;

    SummaryMode(String dbValue) {
        this.dbValue = dbValue;
    }

    @Override
    public String dbValue() {
        return dbValue;
    }

    public static SummaryMode fromDb(String value) {
        return DbEnum.fromDb(SummaryMode.class, value);
    }
}
