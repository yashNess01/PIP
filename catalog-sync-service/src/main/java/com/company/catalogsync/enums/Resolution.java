package com.company.catalogsync.enums;

/** Whether a rejected record has been fixed by a later resubmission. Stored values: see V2__enum_check_constraints.sql. */
public enum Resolution implements DbEnum {
    OPEN("OPEN"),
    RESOLVED("RESOLVED");

    private final String dbValue;

    Resolution(String dbValue) {
        this.dbValue = dbValue;
    }

    @Override
    public String dbValue() {
        return dbValue;
    }

    public static Resolution fromDb(String value) {
        return DbEnum.fromDb(Resolution.class, value);
    }
}
