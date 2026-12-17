package com.company.catalogsync.validation.rules;

import com.company.catalogsync.enums.CanonicalField;
import com.company.catalogsync.enums.ReasonCode;
import com.company.catalogsync.model.CanonicalRecord;
import com.company.catalogsync.model.Violation;
import com.company.catalogsync.util.Decimals;
import com.company.catalogsync.validation.ValidationRule;
import com.company.catalogsync.validation.ValidationSettings;

import lombok.RequiredArgsConstructor;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

/** R-PRICE-FORMAT, R-PRICE-NONPOSITIVE, R-PRICE-RANGE, R-PRICE-ABOVE-MRP. */
@RequiredArgsConstructor
public class PriceRule implements ValidationRule {

    private final ValidationSettings settings;

    @Override
    public int order() {
        return 400;
    }

    @Override
    public List<RuleDescription> describe() {
        return List.of(
                new RuleDescription(ReasonCode.R_PRICE_FORMAT, "mrp, price", "Plain decimal, at most 2 decimal places"),
                new RuleDescription(ReasonCode.R_PRICE_NONPOSITIVE, "mrp, price", "Greater than 0"),
                new RuleDescription(ReasonCode.R_PRICE_RANGE, "mrp, price", "At most " + settings.maxPrice().toPlainString()),
                new RuleDescription(ReasonCode.R_PRICE_ABOVE_MRP, "price", "price <= mrp"));
    }

    @Override
    public void validate(CanonicalRecord record, List<Violation> violations) {
        Optional<BigDecimal> mrp = check(record, CanonicalField.MRP, violations);
        Optional<BigDecimal> price = check(record, CanonicalField.PRICE, violations);
        if (mrp.isPresent() && price.isPresent() && price.get().compareTo(mrp.get()) > 0) {
            violations.add(Violation.of(ReasonCode.R_PRICE_ABOVE_MRP, "price",
                    "price " + price.get().toPlainString() + " exceeds mrp " + mrp.get().toPlainString(),
                    price.get().toPlainString()));
        }
    }

    /** Returns the value only when it passed every check, so price-vs-mrp compares sane values. */
    private Optional<BigDecimal> check(CanonicalRecord record, CanonicalField field, List<Violation> violations) {
        String raw = record.get(field);
        if (raw == null) {
            return Optional.empty();
        }
        String name = field.header();
        Optional<BigDecimal> parsed = Decimals.parsePrice(raw);
        if (parsed.isEmpty()) {
            violations.add(Violation.of(ReasonCode.R_PRICE_FORMAT, name,
                    name + " " + raw + " is not a plain decimal with at most 2 decimal places", raw));
            return Optional.empty();
        }
        BigDecimal v = parsed.get();
        if (v.signum() <= 0) {
            violations.add(Violation.of(ReasonCode.R_PRICE_NONPOSITIVE, name, name + " " + raw + " must be greater than 0", raw));
            return Optional.empty();
        }
        if (v.compareTo(settings.maxPrice()) > 0) {
            violations.add(Violation.of(ReasonCode.R_PRICE_RANGE, name,
                    name + " " + raw + " is above the maximum " + settings.maxPrice().toPlainString(), raw));
            return Optional.empty();
        }
        return parsed;
    }
}
