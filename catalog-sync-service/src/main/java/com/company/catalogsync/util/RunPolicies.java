package com.company.catalogsync.util;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Threshold and guard calculations used before promotion. */
public final class RunPolicies {

    private RunPolicies() {
    }

    /** Percentage of rejected rows, 2 decimals; 0 when there were no rows. */
    public static BigDecimal rejectRatio(int rejected, int total) {
        if (total <= 0) {
            return BigDecimal.ZERO.setScale(2);
        }
        return BigDecimal.valueOf(rejected).multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(total), 2, RoundingMode.HALF_UP);
    }

    public static boolean exceedsThreshold(BigDecimal ratioPct, BigDecimal thresholdPct) {
        return ratioPct.compareTo(thresholdPct) > 0;
    }

    /** True when deactivating {@code toDeactivate} of {@code active} products would exceed the guard. */
    public static boolean exceedsDeactivationGuard(long toDeactivate, long active, BigDecimal guardPct) {
        if (active <= 0 || toDeactivate <= 0) {
            return false;
        }
        return percent(toDeactivate, active).compareTo(guardPct) > 0;
    }

    /** part as a percentage of whole, 2 decimals; 0 when whole is 0. */
    public static BigDecimal percent(long part, long whole) {
        if (whole <= 0) {
            return BigDecimal.ZERO.setScale(2);
        }
        return BigDecimal.valueOf(part).multiply(BigDecimal.valueOf(100)).divide(BigDecimal.valueOf(whole), 2, RoundingMode.HALF_UP);
    }
}
