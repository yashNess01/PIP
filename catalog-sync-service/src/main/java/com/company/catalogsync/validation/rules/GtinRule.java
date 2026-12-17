package com.company.catalogsync.validation.rules;

import com.company.catalogsync.enums.CanonicalField;
import com.company.catalogsync.enums.ReasonCode;
import com.company.catalogsync.model.CanonicalRecord;
import com.company.catalogsync.model.Violation;
import com.company.catalogsync.validation.GtinValidator;
import com.company.catalogsync.validation.ValidationRule;

import java.util.List;

/** R-GTIN-FORMAT, R-GTIN-CHECKDIGIT, R-GTIN-RESTRICTED. */
public class GtinRule implements ValidationRule {

    private static final String FIELD = CanonicalField.GTIN.header();

    @Override
    public int order() {
        return 300;
    }

    @Override
    public List<RuleDescription> describe() {
        return List.of(
                new RuleDescription(ReasonCode.R_GTIN_FORMAT, FIELD, "Exactly 12 digits, 0-9 only"),
                new RuleDescription(ReasonCode.R_GTIN_CHECKDIGIT, FIELD, "GS1 mod-10 check digit must match"),
                new RuleDescription(ReasonCode.R_GTIN_RESTRICTED, FIELD,
                        "Not all zeros; does not start with 2 or 4 (restricted circulation)"));
    }

    @Override
    public void validate(CanonicalRecord record, List<Violation> violations) {
        String gtin = record.get(CanonicalField.GTIN);
        if (gtin == null) {
            return;
        }
        if (!GtinValidator.hasValidFormat(gtin)) {
            violations.add(Violation.of(ReasonCode.R_GTIN_FORMAT, FIELD,
                    "gtin " + gtin + " must be exactly 12 digits (0-9 only)", gtin));
            return;
        }
        if (!GtinValidator.hasValidCheckDigit(gtin)) {
            violations.add(Violation.of(ReasonCode.R_GTIN_CHECKDIGIT, FIELD,
                    "gtin " + gtin + ": check digit should be " + GtinValidator.expectedCheckDigit(gtin), gtin));
            return;
        }
        if (GtinValidator.isRestricted(gtin)) {
            violations.add(Violation.of(ReasonCode.R_GTIN_RESTRICTED, FIELD,
                    "gtin " + gtin + " is not a globally unique GTIN", gtin));
        }
    }
}
