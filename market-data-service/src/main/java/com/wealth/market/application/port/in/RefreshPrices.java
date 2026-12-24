package com.wealth.market.application.port.in;

/** Fetches the latest price of every tracked ticker, stores it and publishes it. */
public interface RefreshPrices {

    /** Returns only when Kafka has confirmed every event. Throws if one was rejected. */
    void refresh();
}
