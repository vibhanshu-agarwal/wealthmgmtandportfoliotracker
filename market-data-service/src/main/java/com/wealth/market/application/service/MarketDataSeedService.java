package com.wealth.market.application.service;

import com.wealth.market.application.port.in.SeedPrices;
import com.wealth.market.application.port.out.PriceEventPublisher;
import com.wealth.market.application.port.out.PriceStore;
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
 * MongoDB {@code market_prices} collection, then publishes a {@link PriceUpdatedEvent} for
 * each seeded ticker to the {@code market-prices} Kafka topic so that insight-service's Redis
 * cache is hydrated without requiring a service restart.
 *
 * <p>Documents outside the 160-ticker set are left untouched (design requirement P9).
 * Upsert semantics mean running the seeder twice is a no-op at the value level: the same
 * {@code (ticker, userId)} pair yields a byte-identical {@code currentPrice} by construction
 * of {@link DeterministicPriceCalculator}.
 */
public class MarketDataSeedService implements SeedPrices {

    private static final Logger log = LoggerFactory.getLogger(MarketDataSeedService.class);

    private final PriceStore priceStore;
    private final SeedTickerRegistry registry;
    private final PriceEventPublisher eventPublisher;

    public MarketDataSeedService(PriceStore priceStore,
                                 SeedTickerRegistry registry,
                                 PriceEventPublisher eventPublisher) {
        this.priceStore = priceStore;
        this.registry = registry;
        this.eventPublisher = eventPublisher;
    }

    @Override
    public SeedResult seed(String userId) {
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        Instant historyObservedAt = now.minus(25, ChronoUnit.HOURS);

        // Collect prices and events together so that the store and the events use the identical
        // computed price. Events are published only after the store has accepted the prices:
        // this prevents Redis from being hydrated for documents that never persisted.
        List<SeededPrice> prices = new ArrayList<>();
        List<PriceUpdatedEvent> pendingEvents = new ArrayList<>();

        for (SeedTicker t : registry.active()) {
            BigDecimal seededPrice = DeterministicPriceCalculator.compute(t.basePrice(), t.ticker(), userId);
            prices.add(new SeededPrice(t.ticker(), seededPrice, t.quoteCurrency(), now));

            // compute() never returns null: SeedTickerRegistry rejects a missing basePrice.
            BigDecimal historyPrice = DeterministicPriceCalculator.computeHistory(
                    seededPrice, t.ticker(), userId);
            // History observation first (25h ago), then current — gives insight-service ≥2
            // distinct observedAt values for trend calculation.
            pendingEvents.add(new PriceUpdatedEvent(
                    t.ticker(), historyPrice, t.quoteCurrency(), historyObservedAt, null, null));
            pendingEvents.add(new PriceUpdatedEvent(
                    t.ticker(), seededPrice, t.quoteCurrency(), now, null, null));
        }

        SeedOutcome outcome = priceStore.seed(prices);

        // The prices are stored: now publish (best-effort, consistent with
        // StartupHydrationService; a send failure is logged and does not roll back the seed).
        int published = 0;
        for (PriceUpdatedEvent event : pendingEvents) {
            try {
                eventPublisher.publish(event);
                published++;
            } catch (Exception e) {
                log.warn("seed: failed to publish PriceUpdatedEvent for ticker {}: {}",
                        event.ticker(), e.getMessage());
            }
        }

        log.info("Golden-state market-data seed complete: userId={} upserts={} modified={} matched={} eventsPublished={}",
                userId, outcome.upserts(), outcome.modified(), outcome.matched(), published);
        return new SeedResult(registry.active().size());
    }
}
