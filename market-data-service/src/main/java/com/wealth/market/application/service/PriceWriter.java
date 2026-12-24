package com.wealth.market.application.service;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.wealth.market.application.port.out.PriceEventOutbox;
import com.wealth.market.application.port.out.PriceStore;
import com.wealth.market.application.port.out.PriceStore.SeedOutcome;
import com.wealth.market.application.port.out.PriceStore.SeededPrice;
import com.wealth.market.domain.AssetPrice;
import com.wealth.market.events.PriceUpdatedEvent;

/** Saves a price and the event about it in one transaction: both are stored, or neither is (ADR-007). */
@Component
public class PriceWriter {

    private final PriceStore priceStore;
    private final PriceEventOutbox outbox;

    public PriceWriter(PriceStore priceStore, PriceEventOutbox outbox) {
        this.priceStore = priceStore;
        this.outbox = outbox;
    }

    /** @param quoteCurrency ISO currency code; null keeps the stored one */
    @Transactional
    public void record(String ticker, BigDecimal newPrice, String quoteCurrency) {
        // Milliseconds are what MongoDB stores and the most the event contract allows.
        Instant observedAt = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        AssetPrice price = priceStore.find(ticker).orElseGet(() -> new AssetPrice(ticker, null));

        // A document without a price has a time, but it is not the time of an earlier price.
        BigDecimal previousPrice = price.getCurrentPrice();
        Instant previousAt = previousPrice == null ? null : price.getUpdatedAt();

        price.recordNewObservation(newPrice, observedAt);
        if (quoteCurrency != null) {
            price.setQuoteCurrency(quoteCurrency);
        }
        priceStore.save(price);
        outbox.add(List.of(new PriceUpdatedEvent(
                ticker, newPrice, price.getQuoteCurrency(), observedAt, previousPrice, previousAt)));
    }

    @Transactional
    public SeedOutcome seed(List<SeededPrice> prices, List<PriceUpdatedEvent> events) {
        SeedOutcome outcome = priceStore.seed(prices);
        outbox.add(events);
        return outcome;
    }
}
