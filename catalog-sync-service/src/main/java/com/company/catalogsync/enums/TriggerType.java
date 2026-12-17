package com.company.catalogsync.enums;

/** What started a run. Stored values: see V2__enum_check_constraints.sql. */
public enum TriggerType implements DbEnum {
    SCHEDULED("SCHEDULED"),
    MANUAL("MANUAL"),
    UPLOAD("UPLOAD"),
    FOLDER("FOLDER"),
    RETRY("RETRY"),
    RESUBMIT("RESUBMIT");

    private final String dbValue;

    TriggerType(String dbValue) {
        this.dbValue = dbValue;
    }

    @Override
    public String dbValue() {
        return dbValue;
    }

    public static TriggerType fromDb(String value) {
        return DbEnum.fromDb(TriggerType.class, value);
    }
}
