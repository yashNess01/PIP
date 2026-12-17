package com.company.catalogsync.validation.rules;

import com.company.catalogsync.enums.ReasonCode;
import com.company.catalogsync.model.Violation;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static com.company.catalogsync.enums.CanonicalField.GTIN;
import static com.company.catalogsync.validation.rules.RuleTestSupport.codes;
import static com.company.catalogsync.validation.rules.RuleTestSupport.run;
import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("GTIN rule (R-GTIN-FORMAT, R-GTIN-CHECKDIGIT, R-GTIN-RESTRICTED)")
class GtinRuleTest {

    private final GtinRule rule = new GtinRule();

    @ParameterizedTest(name = "accepts {0}")
    @ValueSource(strings = {"036000291452", "901234567898", "006381333935"})
    void acceptsValidTwelveDigitGtin(String gtin) {
        assertThat(run(rule, GTIN, gtin)).isEmpty();
    }

    @ParameterizedTest(name = "\"{0}\" -> R-GTIN-FORMAT")
    @ValueSource(strings = {"96385074", "12345678901", "8901234567890", "10614141000415",
            "90123456789A", "9012-3456789", "9012345678.8"})
    void rejectsAnythingButExactlyTwelveDigits(String gtin) {
        List<Violation> v = run(rule, GTIN, gtin);
        assertThat(codes(v)).containsExactly(ReasonCode.R_GTIN_FORMAT);
        assertThat(v.get(0).message()).contains("must be exactly 12 digits");
    }

    @Test
    void wrongCheckDigitNamesTheExpectedDigit() {
        List<Violation> v = run(rule, GTIN, "901234567899");
        assertThat(codes(v)).containsExactly(ReasonCode.R_GTIN_CHECKDIGIT);
        assertThat(v.get(0).message()).contains("check digit should be 8");
        assertThat(v.get(0).value()).isEqualTo("901234567899");
    }

    @ParameterizedTest(name = "{0} ({1}) -> R-GTIN-RESTRICTED")
    @CsvSource({
            "000000000000, all zeros",
            "201234567899, variable measure prefix 2",
            "412345678903, in-store prefix 4"
    })
    void rejectsRestrictedCirculationNumbers(String gtin, String why) {
        assertThat(codes(run(rule, GTIN, gtin))).containsExactly(ReasonCode.R_GTIN_RESTRICTED);
    }

    @Test
    void missingGtinIsLeftToTheRequiredRule() {
        assertThat(run(rule)).isEmpty();
    }

    @Test
    void reportsOnlyTheFirstFailureSoThePartnerFixesOneThingAtATime() {
        assertThat(codes(run(rule, GTIN, "12AB"))).containsExactly(ReasonCode.R_GTIN_FORMAT);
    }
}
