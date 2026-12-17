package com.company.catalogsync.enums;

import java.util.Arrays;

/**
 * An enum whose stored database value is declared explicitly.
 *
 * <p>The Java constant name and the value in the database are separate on purpose: to rename
 * a stored value, change {@link #dbValue()} here and add a new migration that updates the rows and
 * the CHECK constraint (see {@code db/migration/V4__rename_feed_type_delta_to_partial.sql}).
 * Never edit a migration that has already run: Flyway then refuses to start.
 */
public interface DbEnum {

    String dbValue();

    static <E extends Enum<E> & DbEnum> E fromDb(Class<E> type, String value) {
        if (value == null) {
            return null;
        }
        return Arrays.stream(type.getEnumConstants())
                .filter(e -> e.dbValue().equalsIgnoreCase(value.trim()))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException(
                        "Unknown " + type.getSimpleName() + " value: " + value));
    }
}
