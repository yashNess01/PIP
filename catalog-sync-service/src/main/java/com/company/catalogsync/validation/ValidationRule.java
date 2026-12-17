package com.company.catalogsync.validation;

import com.company.catalogsync.enums.ReasonCode;
import com.company.catalogsync.model.CanonicalRecord;
import com.company.catalogsync.model.Violation;

import java.util.List;

/**
 * One record-level rule. A rule adds every failure it finds; it never stops the others,
 * so a partner can fix all problems of a row in one pass.
 *
 * <p>A new rule is one class implementing this interface (registered as a bean) plus a
 * reason_code row.
 */
public interface ValidationRule {

    /** Lower runs first: 100 structure, 200 mandatory, 300 format, 400 business. */
    int order();

    /** Reason codes this rule can produce, with the constraint it checks (for the rules download). */
    List<RuleDescription> describe();

    void validate(CanonicalRecord record, List<Violation> violations);

    record RuleDescription(ReasonCode code, String field, String constraint) {
    }
}
