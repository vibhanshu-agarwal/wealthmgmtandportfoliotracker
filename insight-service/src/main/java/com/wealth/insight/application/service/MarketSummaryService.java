package com.wealth.insight.application.service;

import com.wealth.insight.application.port.in.GetMarketSummary;
import com.wealth.insight.application.port.out.AiInsightService;
import com.wealth.insight.domain.AdvisorUnavailableException;
import com.wealth.insight.domain.CatalogEntry;
import com.wealth.insight.domain.SentimentSource;
import com.wealth.insight.domain.TickerSummary;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/** Adds the catalog currency and the AI text to the market data. */
@Service
public class MarketSummaryService implements GetMarketSummary {

    private static final Logger log = LoggerFactory.getLogger(MarketSummaryService.class);

    private final MarketDataService marketDataService;
    private final AiInsightService aiInsightService;
    private final TickerCatalogService catalog;

    public MarketSummaryService(MarketDataService marketDataService,
                                AiInsightService aiInsightService,
                                TickerCatalogService catalog) {
        this.marketDataService = marketDataService;
        this.aiInsightService = aiInsightService;
        this.catalog = catalog;
    }

    @Override
    public Map<String, TickerSummary> all() {
        Map<String, TickerSummary> summaries = new LinkedHashMap<>();
        marketDataService.getMarketSummary().forEach((ticker, summary) ->
                summaries.put(ticker, summary.withQuoteCurrency(quoteCurrencyOf(summary.ticker()))));
        return summaries;
    }

    /** When the AI is unavailable, the prices are still returned, without AI text. */
    @Override
    public Optional<TickerSummary> byTicker(String ticker) {
        TickerSummary summary = marketDataService.getTickerSummary(ticker);
        if (summary == null || summary.latestPrice() == null) {
            return Optional.empty();
        }

        String aiSummary = null;
        SentimentSource aiSummarySource = null;
        try {
            aiSummary = aiInsightService.getSentiment(summary.ticker(), summary);
            if (aiSummary != null) {
                aiSummarySource = aiInsightService.sentimentSource();
            }
        } catch (AdvisorUnavailableException e) {
            log.warn("AI sentiment unavailable for {}: {}", ticker, e.getMessage());
        }

        return Optional.of(new TickerSummary(
                summary.ticker(),
                summary.latestPrice(),
                summary.priceHistory(),
                summary.trendPercent(),
                aiSummary,
                quoteCurrencyOf(summary.ticker()),
                aiSummarySource
        ));
    }

    /** The ticker's catalog quote currency, or null when it is not in the catalog. */
    private String quoteCurrencyOf(String ticker) {
        return catalog.find(ticker).map(CatalogEntry::quoteCurrency).orElse(null);
    }
}
