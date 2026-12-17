package com.company.catalogsync.enums;

/** Level of a validation rule. Stored values: see V2__enum_check_constraints.sql. */
public enum RuleLevel implements DbEnum {
    FILE("FILE"),
    RECORD("RECORD");

    private final String dbValue;

    RuleLevel(String dbValue) {
        this.dbValue = dbValue;
    }

    @Override
    public String dbValue() {
        return dbValue;
    }

    public static RuleLevel fromDb(String value) {
        return DbEnum.fromDb(RuleLevel.class, value);
    }
}
