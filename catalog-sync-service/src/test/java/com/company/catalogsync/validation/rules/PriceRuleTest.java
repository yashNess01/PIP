package com.company.catalogsync.validation.rules;

import com.company.catalogsync.enums.ReasonCode;
import com.company.catalogsync.validation.TestRecords;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static com.company.catalogsync.enums.CanonicalField.MRP;
import static com.company.catalogsync.enums.CanonicalField.PRICE;
import static com.company.catalogsync.validation.rules.RuleTestSupport.codes;
import static com.company.catalogsync.validation.rules.RuleTestSupport.run;
import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Price rule (R-PRICE-FORMAT, R-PRICE-NONPOSITIVE, R-PRICE-RANGE, R-PRICE-ABOVE-MRP)")
class PriceRuleTest {

    private final PriceRule rule = new PriceRule(TestRecords.settings());

    @ParameterizedTest(name = "mrp {0}, price {1} is valid")
    @CsvSource({"54999.00, 48999.00", "100, 100", "0.01, 0.01", "10000000.00, 9999999.99", "99.5, 99"})
    void acceptsPositiveTwoDecimalPricesUpToMrp(String mrp, String price) {
        assertThat(run(rule, MRP, mrp, PRICE, price)).isEmpty();
    }

    @ParameterizedTest(name = "price \"{0}\" -> R-PRICE-FORMAT")
    @ValueSource(strings = {"12.345", "1,299.00", "₹100", "abc", "1e3", "12."})
    void rejectsValuesThatAreNotPlainTwoDecimalNumbers(String price) {
        assertThat(codes(run(rule, MRP, "2000.00", PRICE, price))).containsExactly(ReasonCode.R_PRICE_FORMAT);
    }

    @ParameterizedTest(name = "price {0} -> R-PRICE-NONPOSITIVE")
    @ValueSource(strings = {"0", "0.00", "-1.00"})
    void rejectsZeroAndNegative(String price) {
        assertThat(codes(run(rule, MRP, "100.00", PRICE, price))).containsExactly(ReasonCode.R_PRICE_NONPOSITIVE);
    }

    @Test
    void rejectsAboveTheConfiguredCeiling() {
        assertThat(codes(run(rule, MRP, "10000000.01", PRICE, "100.00"))).containsExactly(ReasonCode.R_PRICE_RANGE);
    }

    @Test
    void sellingPriceAboveMrpIsIllegalInIndia() {
        var v = run(rule, MRP, "999.00", PRICE, "1299.00");
        assertThat(codes(v)).containsExactly(ReasonCode.R_PRICE_ABOVE_MRP);
        assertThat(v.get(0).message()).isEqualTo("price 1299.00 exceeds mrp 999.00");
    }

    @Test
    void doesNotCompareWithAnInvalidMrp() {
        // only the format error is reported: comparing price with a broken MRP would add noise
        assertThat(codes(run(rule, MRP, "abc", PRICE, "10.00"))).containsExactly(ReasonCode.R_PRICE_FORMAT);
    }

    @Test
    void reportsBothColumnsWhenBothAreWrong() {
        assertThat(codes(run(rule, MRP, "-5", PRICE, "x"))).containsExactlyInAnyOrder(
                ReasonCode.R_PRICE_NONPOSITIVE, ReasonCode.R_PRICE_FORMAT);
    }

    @Test
    void missingPricesAreLeftToTheRequiredRule() {
        assertThat(run(rule)).isEmpty();
    }
}
