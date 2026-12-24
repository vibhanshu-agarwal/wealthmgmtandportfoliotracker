package com.wealth.market.application.port.in;

/** Writes the fixed demo price of every active ticker and publishes it. */
public interface SeedPrices {

    SeedResult seed(String userId);

    record SeedResult(int pricesUpserted) {}
}
