package com.company.catalogsync.validation.rules;

import com.company.catalogsync.enums.CanonicalField;
import com.company.catalogsync.enums.ReasonCode;
import com.company.catalogsync.model.CanonicalRecord;
import com.company.catalogsync.model.Violation;
import com.company.catalogsync.validation.ValidationRule;

import java.util.List;

/** R-REQUIRED: one violation per missing required field. */
public class RequiredFieldsRule implements ValidationRule {

    @Override
    public int order() {
        return 200;
    }

    @Override
    public List<RuleDescription> describe() {
        return List.of(new RuleDescription(ReasonCode.R_REQUIRED, "gtin, partner_sku, product_name, brand, category, mrp, price",
                "Required value missing or blank"));
    }

    @Override
    public void validate(CanonicalRecord record, List<Violation> violations) {
        for (CanonicalField f : CanonicalField.requiredFields()) {
            if (!record.has(f)) {
                violations.add(Violation.of(ReasonCode.R_REQUIRED, f.header(), f.header() + " is required", null));
            }
        }
    }
}
