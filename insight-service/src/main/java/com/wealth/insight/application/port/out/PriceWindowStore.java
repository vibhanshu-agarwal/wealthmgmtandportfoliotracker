package com.wealth.insight.application.port.out;

import com.wealth.market.events.PriceUpdatedEvent;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

/** Keeps the latest price and the most recent price observations of each ticker. */
public interface PriceWindowStore {

    void record(PriceUpdatedEvent event);

    /** Tickers updated in the last 24 hours. */
    Set<String> recentTickers();

    PriceWindow load(String ticker);

    /**
     * @param latestPrice null when the ticker has no price
     * @param observed    true when the prices come from dated observations. False for the older price
     *                    list, which can hold the same observation twice and so must not give a trend
     */
    record PriceWindow(BigDecimal latestPrice, List<BigDecimal> newestFirst, boolean observed) {}
}
