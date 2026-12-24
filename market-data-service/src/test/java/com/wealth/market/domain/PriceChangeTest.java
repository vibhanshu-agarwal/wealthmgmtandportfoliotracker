package com.wealth.market.domain;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class PriceChangeTest {

    private static final Instant NOW = Instant.parse("2026-12-24T09:00:00Z");

    @ParameterizedTest
    @CsvSource({
            "17, SINCE_PREVIOUS_SNAPSHOT",
            "18, WITHIN_24H_WINDOW",
            "36, WITHIN_24H_WINDOW",
            "37, SINCE_PREVIOUS_SNAPSHOT"
    })
    void basisDependsOnTheAgeOfTheReference(long hours, String basis) {
        PriceChange change = PriceChange.of(price("195.00", "190.00", NOW.minus(Duration.ofHours(hours))), NOW);

        assertThat(change).isEqualTo(new PriceChange(new BigDecimal("5.0000"), new BigDecimal("2.6316"), basis));
    }

    @Test
    void zeroReferenceGivesZeroPercentInsteadOfFailing() {
        PriceChange change = PriceChange.of(price("5.00", "0", NOW.minus(Duration.ofHours(24))), NOW);

        assertThat(change).isEqualTo(
                new PriceChange(new BigDecimal("5.0000"), new BigDecimal("0.0000"), "WITHIN_24H_WINDOW"));
    }

    @Test
    void changeIsUnknownWithoutAReference() {
        PriceChange unknown = new PriceChange(null, null, null);

        assertThat(PriceChange.of(price("5.00", null, NOW), NOW)).isEqualTo(unknown);
        assertThat(PriceChange.of(price("5.00", "4.00", null), NOW)).isEqualTo(unknown);
        assertThat(PriceChange.of(price(null, "4.00", NOW), NOW)).isEqualTo(unknown);
    }

    private static AssetPrice price(String current, String reference, Instant referenceAt) {
        return AssetPrice.restore("AAPL", current == null ? null : new BigDecimal(current), "USD", NOW,
                reference == null ? null : new BigDecimal(reference), referenceAt);
    }
}
