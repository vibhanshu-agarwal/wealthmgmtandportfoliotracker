package com.wealth.market.domain;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;

/**
 * How far a price moved from its reference price. All three values are null when there is no
 * reference: an unknown change is never shown as zero.
 *
 * @param basis {@code WITHIN_24H_WINDOW} if the reference is 18 to 36 hours old,
 *              otherwise {@code SINCE_PREVIOUS_SNAPSHOT}
 */
public record PriceChange(BigDecimal absolute, BigDecimal percent, String basis) {

    private static final long WINDOW_MIN_HOURS = 18;
    private static final long WINDOW_MAX_HOURS = 36;

    public static PriceChange of(AssetPrice price, Instant now) {
        BigDecimal current = price.getCurrentPrice();
        BigDecimal ref = price.getPreviousReferencePrice();
        Instant refAt = price.getPreviousReferenceAt();
        if (current == null || ref == null || refAt == null) {
            return new PriceChange(null, null, null);
        }

        BigDecimal absolute = current.subtract(ref).setScale(4, RoundingMode.HALF_UP);
        BigDecimal percent;
        if (ref.compareTo(BigDecimal.ZERO) != 0) {
            percent = current.subtract(ref)
                    .divide(ref, new MathContext(10, RoundingMode.HALF_UP))
                    .multiply(new BigDecimal("100"))
                    .setScale(4, RoundingMode.HALF_UP);
        } else {
            percent = BigDecimal.ZERO.setScale(4, RoundingMode.HALF_UP);
        }

        long hoursBack = Duration.between(refAt, now).toHours();
        String basis = hoursBack >= WINDOW_MIN_HOURS && hoursBack <= WINDOW_MAX_HOURS
                ? "WITHIN_24H_WINDOW"
                : "SINCE_PREVIOUS_SNAPSHOT";
        return new PriceChange(absolute, percent, basis);
    }
}
