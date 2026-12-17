package com.company.catalogsync.enums;

/** How we authenticate to a partner REST API. Stored values: see V2__enum_check_constraints.sql. */
public enum ApiAuthType implements DbEnum {
    NONE("NONE"),
    API_KEY("API_KEY"),
    BEARER("BEARER");

    private final String dbValue;

    ApiAuthType(String dbValue) {
        this.dbValue = dbValue;
    }

    @Override
    public String dbValue() {
        return dbValue;
    }

    public static ApiAuthType fromDb(String value) {
        return DbEnum.fromDb(ApiAuthType.class, value);
    }
}
