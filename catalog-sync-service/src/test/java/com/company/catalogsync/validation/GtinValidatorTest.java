package com.company.catalogsync.validation;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class GtinValidatorTest {

    @ParameterizedTest
    @ValueSource(strings = {"036000291452", "901234567898", "006381333935"})
    void acceptsValidTwelveDigitGtins(String gtin) {
        assertThat(GtinValidator.hasValidFormat(gtin)).isTrue();
        assertThat(GtinValidator.hasValidCheckDigit(gtin)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "96385074", "12345678901", "8901234567890", "10614141000415",
            "90123456789A", "901234567898 ", " 01234567898", "-01234567898", "9012345678.8", "９０１２３４５６７８９８"})
    void acceptsOnlyExactlyTwelveAsciiDigits(String gtin) {
        assertThat(GtinValidator.hasValidFormat(gtin)).isFalse();
        assertThat(GtinValidator.hasValidCheckDigit(gtin)).isFalse();
    }

    @Test
    void nullIsNotAValidFormat() {
        assertThat(GtinValidator.hasValidFormat(null)).isFalse();
    }

    @Test
    void rejectsWrongCheckDigitAndReportsExpectedDigit() {
        assertThat(GtinValidator.hasValidCheckDigit("901234567899")).isFalse();
        assertThat(GtinValidator.expectedCheckDigit("901234567899")).isEqualTo(8);
    }

    @Test
    void flagsRestrictedPrefixesAndAllZeros() {
        assertThat(GtinValidator.isRestricted("000000000000")).isTrue();
        assertThat(GtinValidator.isRestricted("201234567899")).isTrue();   // 2: variable measure / in-store
        assertThat(GtinValidator.isRestricted("412345678903")).isTrue();   // 4: in-store use
        assertThat(GtinValidator.isRestricted("901234567898")).isFalse();
        assertThat(GtinValidator.isRestricted("036000291452")).isFalse();
    }
}
