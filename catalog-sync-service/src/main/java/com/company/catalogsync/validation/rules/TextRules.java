package com.company.catalogsync.validation.rules;

import com.company.catalogsync.enums.CanonicalField;
import com.company.catalogsync.enums.ReasonCode;
import com.company.catalogsync.model.CanonicalRecord;
import com.company.catalogsync.model.Violation;
import com.company.catalogsync.validation.ValidationRule;

import java.util.List;
import java.util.regex.Pattern;

/** R-SKU-FORMAT, R-NAME-LENGTH, R-FIELD-LENGTH: lengths and characters of the text columns. */
public class TextRules implements ValidationRule {

    private static final Pattern SKU = Pattern.compile("[A-Za-z0-9._-]{1,64}");
    static final int NAME_MIN = 3;
    static final int NAME_MAX = 255;
    static final int BRAND_MAX = 100;
    static final int DESCRIPTION_MAX = 4000;

    @Override
    public int order() {
        return 300;
    }

    @Override
    public List<RuleDescription> describe() {
        return List.of(
                new RuleDescription(ReasonCode.R_SKU_FORMAT, "partner_sku", "Up to 64 characters: letters, digits, - _ ."),
                new RuleDescription(ReasonCode.R_NAME_LENGTH, "product_name", NAME_MIN + " to " + NAME_MAX + " characters"),
                new RuleDescription(ReasonCode.R_FIELD_LENGTH, "brand, description",
                        "brand up to " + BRAND_MAX + ", description up to " + DESCRIPTION_MAX + " characters"));
    }

    @Override
    public void validate(CanonicalRecord record, List<Violation> violations) {
        String sku = record.get(CanonicalField.PARTNER_SKU);
        if (sku != null && !SKU.matcher(sku).matches()) {
            violations.add(Violation.of(ReasonCode.R_SKU_FORMAT, "partner_sku",
                    "partner_sku must be up to 64 letters, digits, - _ or .", sku));
        }
        String name = record.get(CanonicalField.PRODUCT_NAME);
        if (name != null && (name.length() < NAME_MIN || name.length() > NAME_MAX)) {
            violations.add(Violation.of(ReasonCode.R_NAME_LENGTH, "product_name",
                    "product_name has " + name.length() + " characters; allowed " + NAME_MIN + " to " + NAME_MAX, name));
        }
        checkMax(record, CanonicalField.BRAND, BRAND_MAX, violations);
        checkMax(record, CanonicalField.DESCRIPTION, DESCRIPTION_MAX, violations);
    }

    private static void checkMax(CanonicalRecord record, CanonicalField field, int max, List<Violation> violations) {
        String v = record.get(field);
        if (v != null && v.length() > max) {
            violations.add(Violation.of(ReasonCode.R_FIELD_LENGTH, field.header(),
                    field.header() + " has " + v.length() + " characters; maximum " + max, v));
        }
    }
}
