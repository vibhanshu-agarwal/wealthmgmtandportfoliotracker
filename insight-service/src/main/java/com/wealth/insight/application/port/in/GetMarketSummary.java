package com.wealth.insight.application.port.in;

import com.wealth.insight.domain.TickerSummary;

import java.util.Map;
import java.util.Optional;

/** Recent prices and trends, by ticker. */
public interface GetMarketSummary {

    /** Every recently updated ticker with its currency, but without AI text: one model call per ticker is too slow. */
    Map<String, TickerSummary> all();

    /** One ticker with its currency and AI text. Empty when it has no price. */
    Optional<TickerSummary> byTicker(String ticker);
}
