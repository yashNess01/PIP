package com.company.catalogsync.enums;

/** Lifecycle status of a product row. Stored values: see V2__enum_check_constraints.sql. */
public enum ProductStatus implements DbEnum {
    ACTIVE("ACTIVE"),
    INACTIVE("INACTIVE"),
    DISCONTINUED("DISCONTINUED");

    private final String dbValue;

    ProductStatus(String dbValue) {
        this.dbValue = dbValue;
    }

    @Override
    public String dbValue() {
        return dbValue;
    }

    public static ProductStatus fromDb(String value) {
        return DbEnum.fromDb(ProductStatus.class, value);
    }
}
