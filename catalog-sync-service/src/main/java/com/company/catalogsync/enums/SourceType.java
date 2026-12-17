package com.company.catalogsync.enums;

/** Where a partner's data comes from. Stored values: see V2__enum_check_constraints.sql. */
public enum SourceType implements DbEnum {
    API("API"),
    S3("S3"),
    FOLDER("FOLDER"),
    UPLOAD("UPLOAD");

    private final String dbValue;

    SourceType(String dbValue) {
        this.dbValue = dbValue;
    }

    @Override
    public String dbValue() {
        return dbValue;
    }

    public static SourceType fromDb(String value) {
        return DbEnum.fromDb(SourceType.class, value);
    }
}
