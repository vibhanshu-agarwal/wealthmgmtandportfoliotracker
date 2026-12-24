package com.wealth.market.application.port.in;

/** Fetches the latest price of every tracked ticker, stores it and publishes it. */
public interface RefreshPrices {

    /**
     * Returns only when the refresh is complete. A ticker for which the provider has no price does not count.
     *
     * @throws IncompleteRefreshException if a batch failed, a price could not be saved, no price was updated, or
     *                                    Kafka has not confirmed every event. The good prices are saved and sent before
     */
    void refresh();
}
