package com.wealth.insight.domain;

import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;

class PriceTrendPropertyTest {

    @RepeatedTest(100)
    void percent_randomValidList_matchesFormula() {
        ThreadLocalRandom rng = ThreadLocalRandom.current();
        int size = rng.nextInt(2, 11);
        List<BigDecimal> prices = new ArrayList<>();
        for (int i = 0; i < size; i++) {
            prices.add(BigDecimal.valueOf(rng.nextDouble(0.01, 10000.0)));
        }

        BigDecimal result = PriceTrend.percent(prices);
        BigDecimal newest = prices.getFirst();
        BigDecimal oldest = prices.getLast();

        if (oldest.compareTo(BigDecimal.ZERO) == 0) {
            assertThat(result).isNull();
        } else {
            BigDecimal expected = newest.subtract(oldest)
                    .divide(oldest, 4, RoundingMode.HALF_UP)
                    .multiply(BigDecimal.valueOf(100))
                    .setScale(2, RoundingMode.HALF_UP);
            assertThat(result).isEqualByComparingTo(expected);
        }
    }

    @RepeatedTest(100)
    void percent_singleElement_returnsNull() {
        BigDecimal price = BigDecimal.valueOf(ThreadLocalRandom.current().nextDouble(0.01, 10000.0));
        assertThat(PriceTrend.percent(List.of(price))).isNull();
    }

    @Test
    void percent_null_returnsNull() {
        assertThat(PriceTrend.percent(null)).isNull();
    }

    @Test
    void percent_empty_returnsNull() {
        assertThat(PriceTrend.percent(List.of())).isNull();
    }

    @Test
    void percent_oldestZero_returnsNull() {
        assertThat(PriceTrend.percent(
                List.of(new BigDecimal("100"), BigDecimal.ZERO))).isNull();
    }
}
