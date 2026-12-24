package com.wealth.market.application.port.in;

import java.math.BigDecimal;

/** Stores one new price and publishes it. */
public interface UpdatePrice {

    void updatePrice(String ticker, BigDecimal newPrice, String quoteCurrency);
}
