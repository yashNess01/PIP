package com.company.catalogsync.validation.rules;

import com.company.catalogsync.enums.CanonicalField;
import com.company.catalogsync.enums.ReasonCode;
import com.company.catalogsync.model.CanonicalRecord;
import com.company.catalogsync.model.Violation;
import com.company.catalogsync.validation.ValidationRule;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** Runs one rule on one record built from field/value pairs. */
final class RuleTestSupport {

    private RuleTestSupport() {
    }

    static CanonicalRecord record(Object... fieldValuePairs) {
        Map<CanonicalField, String> values = new EnumMap<>(CanonicalField.class);
        for (int i = 0; i + 1 < fieldValuePairs.length; i += 2) {
            values.put((CanonicalField) fieldValuePairs[i], (String) fieldValuePairs[i + 1]);
        }
        return new CanonicalRecord(2, "raw", values);
    }

    static List<Violation> run(ValidationRule rule, Object... fieldValuePairs) {
        List<Violation> violations = new ArrayList<>();
        rule.validate(record(fieldValuePairs), violations);
        return violations;
    }

    static List<ReasonCode> codes(List<Violation> violations) {
        return violations.stream().map(Violation::code).toList();
    }
}
