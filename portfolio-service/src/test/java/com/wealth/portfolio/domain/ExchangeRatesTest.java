package com.wealth.portfolio.domain;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

class ExchangeRatesTest {

    private static final BigDecimal TOLERANCE = new BigDecimal("0.0001");

    private final ExchangeRates rates = new ExchangeRates(Map.of(
            "USD", BigDecimal.ONE,
            "EUR", new BigDecimal("0.92"),
            "GBP", new BigDecimal("0.79"),
            "JPY", new BigDecimal("149.50"),
            "ZRO", BigDecimal.ZERO));

    @Test
    void theSameCurrencyNeedsNoRates() {
        assertThat(ExchangeRates.NONE.rate("EUR", "EUR")).isEqualByComparingTo("1");
    }

    @ParameterizedTest
    @CsvSource({"EUR,USD,1.0870", "USD,EUR,0.92", "EUR,GBP,0.8587", "GBP,JPY,189.2405"})
    void aRateIsDerivedFromTheUnitsPerDollar(String from, String to, BigDecimal expected) {
        assertThat(rates.rate(from, to)).isCloseTo(expected, within(TOLERANCE));
        assertThat(rates.rate(from, to).multiply(rates.rate(to, from))).isCloseTo(BigDecimal.ONE, within(TOLERANCE));
    }

    @ParameterizedTest
    @CsvSource({"XYZ,USD", "USD,XYZ", "ZRO,USD", "USD,ZRO"})
    void anUnknownRateIsAnError_neverOne(String from, String to) {
        assertThatThrownBy(() -> rates.rate(from, to))
                .isInstanceOf(FxRateUnavailableException.class)
                .hasMessageContaining(from)
                .hasMessageContaining(to);
    }
}
