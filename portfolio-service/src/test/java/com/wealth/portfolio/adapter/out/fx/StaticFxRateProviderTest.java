package com.wealth.portfolio.adapter.out.fx;

import com.wealth.portfolio.application.FxProperties;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class StaticFxRateProviderTest {

    @Test
    void usesTheConfiguredRates_andKnowsTheDollarWithoutConfiguration() {
        var props = new FxProperties(
                "USD", new FxProperties.LocalProperties(Map.of("EUR", new BigDecimal("0.80")), 60_000L), null, null);

        assertThat(new StaticFxRateProvider(props).current().rate("EUR", "USD")).isEqualByComparingTo("1.25");
    }
}
