package com.wealth.portfolio.application.port.in;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/** Exchange rates into the base currency. */
public interface GetFxRates {

    FxRates toBase(List<String> currencies);

    /** {@code rates} keeps the order of the request. A rate is null when it is not known, never a made-up 1. */
    record FxRates(String baseCurrency, Map<String, BigDecimal> rates) {}
}
