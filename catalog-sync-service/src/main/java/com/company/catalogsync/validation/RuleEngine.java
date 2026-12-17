package com.company.catalogsync.validation;

import com.company.catalogsync.enums.CanonicalField;
import com.company.catalogsync.enums.ReasonCode;
import com.company.catalogsync.model.CanonicalProduct;
import com.company.catalogsync.model.CanonicalRecord;
import com.company.catalogsync.model.RawRecord;
import com.company.catalogsync.model.RecordOutcome;
import com.company.catalogsync.model.Violation;
import com.company.catalogsync.util.RecordHasher;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Validates one canonical record with every rule; collects all failures, not only the first. */
public class RuleEngine {

    private final List<ValidationRule> rules;
    private final ValidationSettings settings;

    public RuleEngine(List<ValidationRule> rules, ValidationSettings settings) {
        this.rules = rules.stream().sorted(Comparator.comparingInt(ValidationRule::order)).toList();
        this.settings = settings;
    }

    public List<ValidationRule> rules() {
        return rules;
    }

    public RecordOutcome evaluate(RawRecord raw) {
        if (raw.isMalformed()) {
            return new RecordOutcome(raw.rowNum(), raw.rawText(), null, null,
                    List.of(Violation.of(ReasonCode.R_MALFORMED, "row", raw.malformedReason(), null)), null, null, null);
        }
        CanonicalRecord record = CanonicalFormat.toRecord(raw);
        List<Violation> violations = new ArrayList<>();
        for (ValidationRule rule : rules) {
            rule.validate(record, violations);
        }
        String gtin = record.get(CanonicalField.GTIN);
        String sku = record.get(CanonicalField.PARTNER_SKU);
        String ref = record.get(CanonicalField.REJECT_REF);
        if (!violations.isEmpty()) {
            return new RecordOutcome(raw.rowNum(), raw.rawText(), null, null, List.copyOf(violations), gtin, sku, ref);
        }
        CanonicalProduct product = ProductNormalizer.toProduct(record, settings.currency());
        return new RecordOutcome(raw.rowNum(), raw.rawText(), product, RecordHasher.hash(product), List.of(),
                product.gtin(), sku, ref);
    }
}
