package com.company.catalogsync.enums;

/** State of a staged record. Stored values: see V2__enum_check_constraints.sql. */
public enum StagingState implements DbEnum {
    VALID("VALID"),
    CONFLICT("CONFLICT");

    private final String dbValue;

    StagingState(String dbValue) {
        this.dbValue = dbValue;
    }

    @Override
    public String dbValue() {
        return dbValue;
    }

    public static StagingState fromDb(String value) {
        return DbEnum.fromDb(StagingState.class, value);
    }
}
