package com.company.catalogsync.enums;

/** Whether a partner sends its whole catalog (FULL) or only new or changed products (PARTIAL). Stored values: see V4__rename_feed_type_delta_to_partial.sql. */
public enum FeedType implements DbEnum {
    FULL("FULL"),
    PARTIAL("PARTIAL");

    private final String dbValue;

    FeedType(String dbValue) {
        this.dbValue = dbValue;
    }

    @Override
    public String dbValue() {
        return dbValue;
    }

    public static FeedType fromDb(String value) {
        return DbEnum.fromDb(FeedType.class, value);
    }
}
