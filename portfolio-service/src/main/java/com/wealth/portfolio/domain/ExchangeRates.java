package com.wealth.portfolio.domain;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.Map;

/**
 * One set of exchange rates.
 *
 * @param unitsPerUsd units of each currency (ISO 4217 code) that one US dollar buys, with USD itself as 1
 */
public record ExchangeRates(Map<String, BigDecimal> unitsPerUsd) {

    public static final ExchangeRates NONE = new ExchangeRates(Map.of());

    /**
     * How many units of {@code to} one unit of {@code from} buys. Exactly 1 for the same currency,
     * also without any rates.
     *
     * @throws FxRateUnavailableException if one of the two currencies has no rate; never a made-up 1
     */
    public BigDecimal rate(String from, String to) {
        if (from.equals(to)) {
            return BigDecimal.ONE;
        }
        BigDecimal unitsOfFrom = unitsPerUsd.get(from);
        BigDecimal unitsOfTo = unitsPerUsd.get(to);
        if (unitsOfFrom == null || unitsOfFrom.signum() <= 0 || unitsOfTo == null || unitsOfTo.signum() <= 0) {
            throw new FxRateUnavailableException(from, to, null);
        }
        return unitsOfTo.divide(unitsOfFrom, MathContext.DECIMAL64);
    }
}
