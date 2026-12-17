package com.company.catalogsync.enums;

/** Notification event types. Stored values: see V2__enum_check_constraints.sql. */
public enum EventType implements DbEnum {
    RUN_FAILED("RUN_FAILED"),
    RUN_QUARANTINED("RUN_QUARANTINED"),
    FILE_REJECTED("FILE_REJECTED"),
    RUN_SUMMARY("RUN_SUMMARY");

    private final String dbValue;

    EventType(String dbValue) {
        this.dbValue = dbValue;
    }

    @Override
    public String dbValue() {
        return dbValue;
    }

    public static EventType fromDb(String value) {
        return DbEnum.fromDb(EventType.class, value);
    }
}
