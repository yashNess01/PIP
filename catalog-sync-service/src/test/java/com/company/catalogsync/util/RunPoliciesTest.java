package com.company.catalogsync.util;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class RunPoliciesTest {

    private static final BigDecimal THRESHOLD = new BigDecimal("25");
    private static final BigDecimal GUARD = new BigDecimal("20");

    @Test
    void rejectRatioIsPercentWithTwoDecimals() {
        assertThat(RunPolicies.rejectRatio(1, 3)).isEqualByComparingTo("33.33");
        assertThat(RunPolicies.rejectRatio(0, 0)).isEqualByComparingTo("0");
    }

    @Test
    void thresholdIsExclusive() {
        assertThat(RunPolicies.exceedsThreshold(new BigDecimal("25.00"), THRESHOLD)).isFalse();
        assertThat(RunPolicies.exceedsThreshold(new BigDecimal("25.01"), THRESHOLD)).isTrue();
    }

    @Test
    void deactivationGuard() {
        assertThat(RunPolicies.exceedsDeactivationGuard(20, 100, GUARD)).isFalse();
        assertThat(RunPolicies.exceedsDeactivationGuard(21, 100, GUARD)).isTrue();
        assertThat(RunPolicies.exceedsDeactivationGuard(5, 0, GUARD)).isFalse();   // first load
        assertThat(RunPolicies.exceedsDeactivationGuard(0, 100, GUARD)).isFalse();
    }
}
