package com.wealth.insight.application.port.out;

import com.wealth.market.events.PriceUpdatedEvent;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Keeps the latest price and the most recent price observations of each ticker. */
public interface PriceWindowStore {

    /** A repeated event changes nothing. A late one never replaces a newer price. */
    void record(PriceUpdatedEvent event);

    /** Tickers whose newest observation is at most 50 hours old. */
    Set<String> recentTickers();

    PriceWindow load(String ticker);

    /** Reads all of them at once. Fails as a whole when one of them cannot be read. */
    Map<String, PriceWindow> loadAll(Collection<String> tickers);

    /**
     * @param latestPrice null when the ticker has no price
     * @param observed    true when the prices come from dated observations. False for the older price
     *                    list, which can hold the same observation twice and so must not give a trend
     */
    record PriceWindow(BigDecimal latestPrice, List<BigDecimal> newestFirst, boolean observed) {}
}
