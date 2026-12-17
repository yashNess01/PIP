package com.company.catalogsync.enums;

/** Delivery state of an outbox event. Stored values: see V2__enum_check_constraints.sql. */
public enum OutboxStatus implements DbEnum {
    PENDING("PENDING"),
    SENT("SENT"),
    FAILED("FAILED");

    private final String dbValue;

    OutboxStatus(String dbValue) {
        this.dbValue = dbValue;
    }

    @Override
    public String dbValue() {
        return dbValue;
    }

    public static OutboxStatus fromDb(String value) {
        return DbEnum.fromDb(OutboxStatus.class, value);
    }
}
