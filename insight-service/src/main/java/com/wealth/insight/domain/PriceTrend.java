package com.wealth.insight.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/** The change over a window of prices. */
public final class PriceTrend {

    private PriceTrend() {}

    /**
     * Percentage change from the oldest to the newest price, or null with fewer than two prices
     * or an oldest price of zero. The prices must come from distinct observations.
     */
    public static BigDecimal percent(List<BigDecimal> newestFirst) {
        if (newestFirst == null || newestFirst.size() < 2) {
            return null;
        }
        // newest is at index 0, oldest is at the end
        BigDecimal newest = newestFirst.getFirst();
        BigDecimal oldest = newestFirst.getLast();

        if (oldest.compareTo(BigDecimal.ZERO) == 0) {
            return null;
        }

        return newest.subtract(oldest)
                .divide(oldest, 4, RoundingMode.HALF_UP)
                .multiply(BigDecimal.valueOf(100))
                .setScale(2, RoundingMode.HALF_UP);
    }
}
