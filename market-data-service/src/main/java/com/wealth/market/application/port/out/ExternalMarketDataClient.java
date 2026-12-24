package com.wealth.market.application.port.out;

import java.util.Collection;

public interface ExternalMarketDataClient {

    /** Asks for the prices in batches. A batch that fails does not affect the others. */
    FetchedPrices getLatestPrices(Collection<String> tickers);
}

