package com.wealth.portfolio.application.port.out;

import com.wealth.portfolio.domain.ExchangeRates;

/** Source of exchange rates. Implementations must be thread-safe. */
public interface FxRateProvider {

    /**
     * The rates to use now. Never throws: without rates the set is empty.
     *
     * <p>This may call another service, so call it before a transaction starts and not inside one.
     */
    ExchangeRates current();
}
