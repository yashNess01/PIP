package com.company.catalogsync.enums;

/** Access roles. ADMIN includes OPERATOR, which includes VIEWER. PARTNER is scoped to one partner. Stored values: see V2__enum_check_constraints.sql. */
public enum Role implements DbEnum {
    ADMIN("ADMIN"),
    OPERATOR("OPERATOR"),
    VIEWER("VIEWER"),
    PARTNER("PARTNER");

    private final String dbValue;

    Role(String dbValue) {
        this.dbValue = dbValue;
    }

    @Override
    public String dbValue() {
        return dbValue;
    }

    public static Role fromDb(String value) {
        return DbEnum.fromDb(Role.class, value);
    }
}
