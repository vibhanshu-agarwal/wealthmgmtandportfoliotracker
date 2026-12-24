package com.wealth.portfolio.adapter.out.fx;

import com.wealth.portfolio.application.FxProperties;
import com.wealth.portfolio.application.port.out.FxRateProvider;
import com.wealth.portfolio.domain.ExchangeRates;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;

/** Fixed rates for local development, from {@code fx.local.static-rates}. Makes no network calls. */
@Service
@Profile("local")
public class StaticFxRateProvider implements FxRateProvider {

    private final ExchangeRates rates;

    public StaticFxRateProvider(FxProperties props) {
        Map<String, BigDecimal> unitsPerUsd = new HashMap<>();
        if (props.local() != null && props.local().staticRates() != null) {
            unitsPerUsd.putAll(props.local().staticRates());
        }
        unitsPerUsd.putIfAbsent("USD", BigDecimal.ONE);
        this.rates = new ExchangeRates(unitsPerUsd);
    }

    @Override
    public ExchangeRates current() {
        return rates;
    }
}
