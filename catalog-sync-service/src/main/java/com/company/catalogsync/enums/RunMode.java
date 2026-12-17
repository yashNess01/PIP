package com.company.catalogsync.enums;

/** LOAD writes products; VALIDATE_ONLY is a dry run. Stored values: see V2__enum_check_constraints.sql. */
public enum RunMode implements DbEnum {
    LOAD("LOAD"),
    VALIDATE_ONLY("VALIDATE_ONLY");

    private final String dbValue;

    RunMode(String dbValue) {
        this.dbValue = dbValue;
    }

    @Override
    public String dbValue() {
        return dbValue;
    }

    public static RunMode fromDb(String value) {
        return DbEnum.fromDb(RunMode.class, value);
    }
}
