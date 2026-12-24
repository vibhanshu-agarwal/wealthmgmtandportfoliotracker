package com.wealth.market.application.service;

import com.wealth.market.application.port.in.GetPrices;
import com.wealth.market.application.port.in.UpdatePrice;
import com.wealth.market.application.port.out.PriceEventPublisher;
import com.wealth.market.application.port.out.PriceStore;
import com.wealth.market.domain.AssetPrice;
import com.wealth.market.events.PriceUpdatedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Reads stored market prices and owns the write path.
 *
 * <p>A write performs two actions in sequence:
 * 1) persists the latest ticker price (rolling the prior price to the reference
 *    fields via {@link AssetPrice#recordNewObservation})
 * 2) publishes an enriched {@link PriceUpdatedEvent} for downstream consumers
 */
@Service
public class MarketPriceService implements UpdatePrice, GetPrices {

    private static final Logger log = LoggerFactory.getLogger(MarketPriceService.class);

    private final PriceStore priceStore;
    private final PriceEventPublisher eventPublisher;

    public MarketPriceService(PriceStore priceStore, PriceEventPublisher eventPublisher) {
        this.priceStore = priceStore;
        this.eventPublisher = eventPublisher;
    }

    @Override
    public List<AssetPrice> all() {
        return priceStore.findAll();
    }

    @Override
    public List<AssetPrice> byTickers(List<String> tickers) {
        return priceStore.findAll(tickers);
    }

    /**
     * Persists the new price (rolling prior price to reference) and publishes an
     * enriched {@link PriceUpdatedEvent}.
     *
     * @param ticker        asset ticker symbol
     * @param newPrice      new price in {@code quoteCurrency}
     * @param quoteCurrency ISO currency code for the price; null is tolerated for legacy callers
     */
    @Override
    public void updatePrice(String ticker, BigDecimal newPrice, String quoteCurrency) {
        log.info("Updating price for ticker: {} to {} ({})", ticker, newPrice, quoteCurrency);

        Instant observedAt = Instant.now();
        AssetPrice price = priceStore.find(ticker)
                .orElseGet(() -> {
                    AssetPrice ap = new AssetPrice(ticker, null);
                    ap.setQuoteCurrency(quoteCurrency);
                    return ap;
                });

        // Capture reference before overwriting.
        // Only treat the prior value as a valid reference when a real price exists;
        // a shell document (null currentPrice) must not contribute a spurious referenceAt.
        BigDecimal prevRefPrice = price.getCurrentPrice();
        Instant prevRefAt = prevRefPrice != null ? price.getUpdatedAt() : null;

        // Roll prior → reference; set new observation.
        price.recordNewObservation(newPrice, observedAt);
        if (quoteCurrency != null) {
            price.setQuoteCurrency(quoteCurrency);
        }
        priceStore.save(price);

        // Only attach reference if one existed before this update.
        BigDecimal referencePrice = prevRefPrice;
        Instant referenceAt = prevRefAt;

        PriceUpdatedEvent event = new PriceUpdatedEvent(
                ticker, newPrice, price.getQuoteCurrency(), observedAt, referencePrice, referenceAt);
        eventPublisher.publish(event);

        log.info("Published enriched PriceUpdatedEvent to Kafka for ticker: {}", ticker);
    }

    /**
     * Legacy overload retained for call sites that do not supply a currency.
     * Delegates with a null currency so the enrichment fields are best-effort.
     */
    public void updatePrice(String ticker, BigDecimal newPrice) {
        updatePrice(ticker, newPrice, null);
    }
}
