package com.company.catalogsync.validation.rules;

import com.company.catalogsync.enums.CanonicalField;
import com.company.catalogsync.enums.ReasonCode;
import com.company.catalogsync.model.CanonicalRecord;
import com.company.catalogsync.model.Violation;
import com.company.catalogsync.validation.ValidationRule;
import com.company.catalogsync.validation.ValidationSettings;

import lombok.RequiredArgsConstructor;
import java.util.Currency;
import java.util.List;
import java.util.Locale;

/**
 * R-CURRENCY: an optional column. When present it must be an ISO 4217 code and the market currency (INR).
 * Empty means the market currency. Case and surrounding spaces are ignored ("inr " is INR).
 */
@RequiredArgsConstructor
public class CurrencyRule implements ValidationRule {

    private static final String FIELD = CanonicalField.CURRENCY.header();
    private final ValidationSettings settings;

    @Override
    public int order() {
        return 400;
    }

    @Override
    public List<RuleDescription> describe() {
        return List.of(new RuleDescription(ReasonCode.R_CURRENCY, FIELD,
                "ISO 4217 code; only " + settings.currency() + " is accepted (empty means " + settings.currency() + ")"));
    }

    @Override
    public void validate(CanonicalRecord record, List<Violation> violations) {
        String raw = record.get(CanonicalField.CURRENCY);
        if (raw == null) {
            return;
        }
        String code = raw.trim().toUpperCase(Locale.ROOT);
        if (!isIsoCurrency(code)) {
            violations.add(Violation.of(ReasonCode.R_CURRENCY, FIELD,
                    "currency " + raw + " is not an ISO 4217 currency code", raw));
        } else if (!settings.currency().equals(code)) {
            violations.add(Violation.of(ReasonCode.R_CURRENCY, FIELD,
                    "currency " + raw + " is not accepted; send prices in " + settings.currency(), raw));
        }
    }

    static boolean isIsoCurrency(String code) {
        if (code.length() != 3) {
            return false;
        }
        try {
            Currency.getInstance(code);
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
