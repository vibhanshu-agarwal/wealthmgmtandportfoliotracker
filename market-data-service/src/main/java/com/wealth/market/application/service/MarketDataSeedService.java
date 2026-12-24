package com.wealth.market.application.service;

import com.wealth.market.application.port.in.RelayPriceEvents;
import com.wealth.market.application.port.in.RelayPriceEvents.RelayResult;
import com.wealth.market.application.port.in.SeedPrices;
import com.wealth.market.application.port.out.PriceStore.SeedOutcome;
import com.wealth.market.application.port.out.PriceStore.SeededPrice;
import com.wealth.market.application.service.SeedTickerRegistry.SeedTicker;
import com.wealth.market.domain.DeterministicPriceCalculator;
import com.wealth.market.events.PriceUpdatedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

/**
 * Upserts the deterministic golden-state price set for the 160 registry tickers into the
 * MongoDB {@code market_prices} collection, together with a {@link PriceUpdatedEvent} for each
 * seeded ticker, so that insight-service's Redis cache is hydrated without requiring a service
 * restart.
 *
 * <p>Documents outside the 160-ticker set are left untouched (design requirement P9).
 * Upsert semantics mean running the seeder twice is a no-op at the value level: the same
 * {@code (ticker, userId)} pair yields a byte-identical {@code currentPrice} by construction
 * of {@link DeterministicPriceCalculator}.
 */
public class MarketDataSeedService implements SeedPrices {

    private static final Logger log = LoggerFactory.getLogger(MarketDataSeedService.class);

    private final PriceWriter priceWriter;
    private final SeedTickerRegistry registry;
    private final RelayPriceEvents relayPriceEvents;

    public MarketDataSeedService(PriceWriter priceWriter,
                                 SeedTickerRegistry registry,
                                 RelayPriceEvents relayPriceEvents) {
        this.priceWriter = priceWriter;
        this.registry = registry;
        this.relayPriceEvents = relayPriceEvents;
    }

    @Override
    public SeedResult seed(String userId) {
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        Instant historyObservedAt = now.minus(25, ChronoUnit.HOURS);

        // Collect prices and events together so that the store and the events use the identical
        // computed price.
        List<SeededPrice> prices = new ArrayList<>();
        List<PriceUpdatedEvent> events = new ArrayList<>();

        for (SeedTicker t : registry.active()) {
            BigDecimal seededPrice = DeterministicPriceCalculator.compute(t.basePrice(), t.ticker(), userId);
            prices.add(new SeededPrice(t.ticker(), seededPrice, t.quoteCurrency(), now));

            // compute() never returns null: SeedTickerRegistry rejects a missing basePrice.
            BigDecimal historyPrice = DeterministicPriceCalculator.computeHistory(
                    seededPrice, t.ticker(), userId);
            // History observation first (25h ago), then current — gives insight-service ≥2
            // distinct observedAt values for trend calculation.
            events.add(new PriceUpdatedEvent(
                    t.ticker(), historyPrice, t.quoteCurrency(), historyObservedAt, null, null));
            events.add(new PriceUpdatedEvent(
                    t.ticker(), seededPrice, t.quoteCurrency(), now, null, null));
        }

        SeedOutcome outcome = priceWriter.seed(prices, events);
        // The seed is complete even if Kafka is down: the events wait, and OutboxRelayJob sends them later.
        RelayResult relayed = relayPriceEvents.relay();

        log.info("Golden-state market-data seed complete: userId={} upserts={} modified={} matched={} "
                        + "eventsSent={} eventsWaiting={}",
                userId, outcome.upserts(), outcome.modified(), outcome.matched(), relayed.sent(), relayed.waiting());
        return new SeedResult(registry.active().size());
    }
}
