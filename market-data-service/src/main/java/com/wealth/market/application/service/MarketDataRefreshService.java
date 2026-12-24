package com.wealth.market.application.service;

import com.wealth.market.application.port.in.IncompleteRefreshException;
import com.wealth.market.application.port.in.RefreshPrices;
import com.wealth.market.application.port.in.RelayPriceEvents;
import com.wealth.market.application.port.in.RelayPriceEvents.RelayResult;
import com.wealth.catalog.CatalogEntry;
import com.wealth.catalog.SupportedCatalog;
import com.wealth.market.application.port.out.ExternalMarketDataClient;
import com.wealth.market.application.port.out.FetchedPrices;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class MarketDataRefreshService implements RefreshPrices {

    private static final Logger log = LoggerFactory.getLogger(MarketDataRefreshService.class);

    private final PriceWriter priceWriter;
    private final ExternalMarketDataClient externalMarketDataClient;
    private final SupportedCatalog supportedCatalog;
    private final RelayPriceEvents relayPriceEvents;
    private final MeterRegistry meterRegistry;

    public MarketDataRefreshService(PriceWriter priceWriter,
                               ExternalMarketDataClient externalMarketDataClient,
                               SupportedCatalog supportedCatalog,
                               RelayPriceEvents relayPriceEvents,
                               MeterRegistry meterRegistry) {
        this.priceWriter = priceWriter;
        this.externalMarketDataClient = externalMarketDataClient;
        this.supportedCatalog = supportedCatalog;
        this.relayPriceEvents = relayPriceEvents;
        this.meterRegistry = meterRegistry;
    }

    @Override
    public void refresh() {
        MDC.put("marketDataRefreshJobId", UUID.randomUUID().toString());
        Timer.Sample wallClock = Timer.start(meterRegistry);
        try {
            List<String> problems = new ArrayList<>();
            String result = updatePrices(problems);
            meterRegistry.counter("market.data.refresh.outcome", "result", result).increment();
            // Also when there are no new prices: an earlier run may have left events behind.
            sendWaitingEvents(problems);
            if (!problems.isEmpty()) {
                throw new IncompleteRefreshException(String.join("; ", problems));
            }
        } finally {
            wallClock.stop(Timer.builder("market.data.refresh.job")
                    .description("Wall-clock duration of a scheduled market-data refresh run")
                    .register(meterRegistry));
            MDC.remove("marketDataRefreshJobId");
        }
    }

    /** @return the result for the outcome metric */
    private String updatePrices(List<String> problems) {
        Instant started = Instant.now();
        List<String> tickers = resolveTrackedTickers();
        if (tickers.isEmpty()) {
            log.info("MarketDataRefreshJob: no tracked tickers (active catalog); skipping refresh.");
            return "empty";
        }

        log.info("MarketDataRefreshJob: starting refresh for {} ticker(s)", tickers.size());

        FetchedPrices fetched = fetchByProviderSymbol(tickers);
        Map<String, BigDecimal> latestPrices = fetched.prices();

        int updated = 0;
        int skipped = 0;
        int failed = 0;

        for (String ticker : tickers) {
            BigDecimal newPrice = latestPrices.get(ticker);
            if (newPrice == null) {
                log.warn("MarketDataRefreshJob: skipped ticker {} (no price from provider)", ticker);
                skipped++;
                continue;
            }

            try {
                priceWriter.record(ticker, newPrice, null);
                log.info("MarketDataRefreshJob: updated ticker {}", ticker);
                updated++;
            } catch (Exception e) {
                log.error("MarketDataRefreshJob: failed ticker {} cause={}", ticker, e.toString());
                failed++;
            }
        }

        Duration elapsed = Duration.between(started, Instant.now());
        log.info("MarketDataRefreshJob: completed refresh in {} ms; updated={}, skipped={}, failed={}",
                elapsed.toMillis(), updated, skipped, failed);

        meterRegistry.counter("market.data.refresh.tickers", "outcome", "updated").increment(updated);
        meterRegistry.counter("market.data.refresh.tickers", "outcome", "skipped").increment(skipped);
        meterRegistry.counter("market.data.refresh.tickers", "outcome", "failed").increment(failed);

        if (fetched.failedBatches() > 0) {
            problems.add(fetched.failedBatches() + " batch(es) failed at Yahoo");
        }
        if (failed > 0) {
            problems.add(failed + " ticker(s) could not be saved");
        }
        if (updated == 0 && problems.isEmpty()) {
            problems.add("no price was updated");
        }
        if (latestPrices.isEmpty()) {
            return "provider_error";
        }
        return problems.isEmpty() ? "completed" : "incomplete";
    }

    private void sendWaitingEvents(List<String> problems) {
        RelayResult result = relayPriceEvents.relay();
        if (result.waiting() > 0 || result.parked() > 0) {
            problems.add("Not every price event reached Kafka: waiting=" + result.waiting() + " parked=" + result.parked());
        }
    }

    /**
     * Requests each ticker under the catalog's provider symbol (Yahoo moved some crypto assets to
     * new symbols, e.g. UNI-USD to UNI7083-USD, and now serves other tokens under the old ones)
     * and returns the prices keyed by catalog ticker, so everything downstream stays keyed by it.
     */
    private FetchedPrices fetchByProviderSymbol(List<String> tickers) {
        Map<String, String> tickerBySymbol = new LinkedHashMap<>();
        for (String ticker : tickers) {
            String symbol = supportedCatalog.providerSymbol(ticker);
            tickerBySymbol.put(symbol == null ? ticker : symbol, ticker);
        }
        FetchedPrices fetched = externalMarketDataClient.getLatestPrices(List.copyOf(tickerBySymbol.keySet()));
        Map<String, BigDecimal> byTicker = new HashMap<>();
        tickerBySymbol.forEach((symbol, ticker) -> {
            BigDecimal price = fetched.prices().get(symbol);
            if (price != null) {
                byTicker.put(ticker, price);
            }
        });
        return new FetchedPrices(byTicker, fetched.failedBatches());
    }

    /**
     * Tracked tickers = active catalog assets.
     */
    public List<String> resolveTrackedTickers() {
        // Intentionally does not consult Mongo: active() defines what the product supports.
        return supportedCatalog.active().stream()
                .map(CatalogEntry::ticker)
                .filter(t -> t != null && !t.isBlank())
                .map(String::trim)
                .toList();
    }
}
