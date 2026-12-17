package com.company.catalogsync.validation;

import com.company.catalogsync.enums.ProductStatus;
import com.company.catalogsync.enums.ReasonCode;
import com.company.catalogsync.model.RawRecord;
import com.company.catalogsync.model.RecordOutcome;
import com.company.catalogsync.model.Violation;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static com.company.catalogsync.validation.TestRecords.row;
import static org.assertj.core.api.Assertions.assertThat;

class RuleEngineTest {

    private final RuleEngine engine = TestRecords.engine();

    @Test
    void validRowBecomesNormalisedProductWithHash() {
        RecordOutcome out = engine.evaluate(row());
        assertThat(out.isValid()).isTrue();
        assertThat(out.product().gtin()).isEqualTo("901234567898");
        assertThat(out.product().price()).isEqualByComparingTo("48999.00");
        assertThat(out.product().status()).isEqualTo(ProductStatus.ACTIVE);
        assertThat(out.recordHash()).hasSize(64);
    }

    @ParameterizedTest(name = "{0}={1} -> {2}")
    @CsvSource({
            "gtin, '', R-REQUIRED",
            "gtin, 12345, R-GTIN-FORMAT",
            "gtin, 901234567899, R-GTIN-CHECKDIGIT",
            "gtin, 000000000000, R-GTIN-RESTRICTED",
            "price, abc, R-PRICE-FORMAT",
            "price, 0, R-PRICE-NONPOSITIVE",
            "price, 60000.00, R-PRICE-ABOVE-MRP",
            "currency, USD, R-CURRENCY",
            "category, FOOD-XYZ, R-CATEGORY",
            "gst_rate, 12, R-GST-RATE",
            "hsn_code, 12AB, R-HSN-FORMAT",
            "image_url, ftp://x.example/a.jpg, R-URL",
            "status, MAYBE, R-STATUS",
            "unit_of_measure, BOX, R-UNIT-OF-MEASURE"
    })
    void eachRuleRejectsWithItsReasonCode(String column, String value, String expected) {
        RecordOutcome out = engine.evaluate(row(column, value == null ? "" : value));
        assertThat(out.isValid()).isFalse();
        assertThat(out.violations()).extracting(v -> v.code().code()).contains(expected);
    }

    @Test
    void collectsEveryFailureNotOnlyTheFirst() {
        RecordOutcome out = engine.evaluate(row("gtin", "12345", "price", "-1", "unit_of_measure", "BOX"));
        assertThat(out.violations()).extracting(Violation::code)
                .contains(ReasonCode.R_GTIN_FORMAT, ReasonCode.R_UNIT_OF_MEASURE);
        assertThat(out.violations().size()).isGreaterThanOrEqualTo(3);
    }

    @Test
    void malformedRowIsRejectedWithoutMapping() {
        RecordOutcome out = engine.evaluate(RawRecord.malformed(7, "a,\"b", "unclosed quote"));
        assertThat(out.violations()).extracting(Violation::code).containsExactly(ReasonCode.R_MALFORMED);
        assertThat(out.rowNum()).isEqualTo(7);
    }

    @Test
    void identicalProductsHashTheSameAndAChangeChangesTheHash() {
        String a = engine.evaluate(row()).recordHash();
        String b = engine.evaluate(row("price", "48999")).recordHash();  // same value, other scale
        String c = engine.evaluate(row("price", "47999.00")).recordHash();
        assertThat(a).isEqualTo(b).isNotEqualTo(c);
    }
}
