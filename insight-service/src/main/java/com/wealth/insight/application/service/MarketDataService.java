package com.wealth.insight.application.service;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.wealth.insight.application.port.in.RecordPriceUpdate;
import com.wealth.insight.application.port.out.PriceWindowStore;
import com.wealth.insight.application.port.out.PriceWindowStore.PriceWindow;
import com.wealth.insight.domain.PriceTrend;
import com.wealth.insight.domain.TickerSummary;
import com.wealth.market.events.PriceUpdatedEvent;

/** Records market prices and summarises the recent price window of each ticker. */
@Service
public class MarketDataService implements RecordPriceUpdate {

    private static final Logger log = LoggerFactory.getLogger(MarketDataService.class);

    private final PriceWindowStore priceWindows;

    public MarketDataService(PriceWindowStore priceWindows) {
        this.priceWindows = priceWindows;
    }

    @Override
    public void processUpdate(PriceUpdatedEvent event) {
        priceWindows.record(event);
    }

    /** Returns a summary of every recently updated ticker. One that cannot be read is left out. */
    public Map<String, TickerSummary> getMarketSummary() {
        Set<String> tickers = priceWindows.recentTickers();
        Map<String, TickerSummary> summaries = new LinkedHashMap<>();
        try {
            priceWindows.loadAll(tickers).forEach((ticker, window) -> summaries.put(ticker, summary(ticker, window)));
            return summaries;
        } catch (Exception e) {
            log.warn("Failed to read all tickers at once, reading them one by one: {}", e.getMessage());
        }
        for (String ticker : tickers) {
            try {
                summaries.put(ticker, getTickerSummary(ticker));
            } catch (Exception e) {
                log.warn("Failed to build summary for ticker '{}', skipping: {}", ticker, e.getMessage());
            }
        }
        return summaries;
    }

    /** Returns a summary for a single ticker, or a summary with null latestPrice if no data exists. */
    public TickerSummary getTickerSummary(String ticker) {
        return summary(ticker, priceWindows.load(ticker));
    }

    private static TickerSummary summary(String ticker, PriceWindow window) {
        BigDecimal trend = window.observed() ? PriceTrend.percent(window.newestFirst()) : null;
        return new TickerSummary(ticker, window.latestPrice(), window.newestFirst(), trend, null);
    }
}
