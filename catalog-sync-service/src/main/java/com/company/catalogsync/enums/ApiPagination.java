package com.company.catalogsync.enums;

/** Pagination style of a partner REST API. Stored values: see V2__enum_check_constraints.sql. */
public enum ApiPagination implements DbEnum {
    PAGE("PAGE"),
    CURSOR("CURSOR");

    private final String dbValue;

    ApiPagination(String dbValue) {
        this.dbValue = dbValue;
    }

    @Override
    public String dbValue() {
        return dbValue;
    }

    public static ApiPagination fromDb(String value) {
        return DbEnum.fromDb(ApiPagination.class, value);
    }
}
