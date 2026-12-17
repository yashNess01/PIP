package com.company.catalogsync.model;

import com.company.catalogsync.enums.CanonicalField;

import java.util.EnumMap;
import java.util.Map;

/**
 * A row in canonical form: template field to trimmed value. Empty strings are stored as null,
 * so "missing" and "blank" are the same thing for the rules.
 */
public final class CanonicalRecord {

    private final int rowNum;
    private final String rawText;
    private final Map<CanonicalField, String> values;

    public CanonicalRecord(int rowNum, String rawText, Map<CanonicalField, String> values) {
        this.rowNum = rowNum;
        this.rawText = rawText;
        this.values = new EnumMap<>(CanonicalField.class);
        values.forEach((k, v) -> {
            if (v != null && !v.isBlank()) {
                this.values.put(k, v.trim());
            }
        });
    }

    public int rowNum() {
        return rowNum;
    }

    public String rawText() {
        return rawText;
    }

    public String get(CanonicalField field) {
        return values.get(field);
    }

    public boolean has(CanonicalField field) {
        return values.containsKey(field);
    }

    public Map<CanonicalField, String> asMap() {
        return Map.copyOf(values);
    }
}
