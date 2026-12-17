package com.company.catalogsync.validation.rules;

import com.company.catalogsync.enums.ReasonCode;
import com.company.catalogsync.model.Violation;
import com.company.catalogsync.validation.TestRecords;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static com.company.catalogsync.enums.CanonicalField.CURRENCY;
import static com.company.catalogsync.validation.rules.RuleTestSupport.codes;
import static com.company.catalogsync.validation.rules.RuleTestSupport.run;
import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Currency rule (R-CURRENCY): ISO 4217, INR only, empty means INR")
class CurrencyRuleTest {

    private final CurrencyRule rule = new CurrencyRule(TestRecords.settings());

    @ParameterizedTest(name = "accepts \"{0}\"")
    @ValueSource(strings = {"INR", "inr", " Inr "})
    void acceptsInrInAnyCase(String value) {
        assertThat(run(rule, CURRENCY, value)).isEmpty();
    }

    @Test
    void emptyCurrencyDefaultsToInr() {
        assertThat(run(rule, CURRENCY, "")).isEmpty();
        assertThat(run(rule)).isEmpty();
    }

    @ParameterizedTest(name = "\"{0}\" is a real currency but not INR")
    @ValueSource(strings = {"USD", "EUR", "AED"})
    void rejectsOtherRealCurrencies(String value) {
        List<Violation> v = run(rule, CURRENCY, value);
        assertThat(codes(v)).containsExactly(ReasonCode.R_CURRENCY);
        assertThat(v.get(0).message()).contains("send prices in INR");
    }

    @ParameterizedTest(name = "\"{0}\" is not an ISO 4217 code")
    @ValueSource(strings = {"RS", "Rs.", "RUPEE", "XYZ", "₹"})
    void rejectsValuesThatAreNotCurrencyCodes(String value) {
        List<Violation> v = run(rule, CURRENCY, value);
        assertThat(codes(v)).containsExactly(ReasonCode.R_CURRENCY);
        assertThat(v.get(0).message()).contains("not an ISO 4217");
    }
}
