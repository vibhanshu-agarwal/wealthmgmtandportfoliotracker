package com.wealth.portfolio.application.service;

import com.wealth.portfolio.application.FxProperties;
import com.wealth.portfolio.application.port.in.GetFxRates;
import com.wealth.portfolio.application.port.out.FxRateProvider;
import com.wealth.portfolio.domain.ExchangeRates;
import com.wealth.portfolio.domain.FxRateUnavailableException;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

@Service
public class FxRatesService implements GetFxRates {

    private static final Pattern ISO_CODE = Pattern.compile("[A-Z]{3}");

    private final FxRateProvider fxRateProvider;
    private final FxProperties fxProperties;

    public FxRatesService(FxRateProvider fxRateProvider, FxProperties fxProperties) {
        this.fxRateProvider = fxRateProvider;
        this.fxProperties = fxProperties;
    }

    @Override
    public FxRates toBase(List<String> currencies) {
        String base = fxProperties.baseCurrency();
        ExchangeRates current = fxRateProvider.current();
        Map<String, BigDecimal> rates = new LinkedHashMap<>();
        for (String currency : currencies) {
            rates.put(currency, rateOrNull(current, currency, base));
        }
        return new FxRates(base, rates);
    }

    private static BigDecimal rateOrNull(ExchangeRates current, String currency, String base) {
        if (!ISO_CODE.matcher(currency).matches()) {
            return null;
        }
        try {
            return current.rate(currency, base);
        } catch (FxRateUnavailableException e) {
            return null;
        }
    }
}
