package com.wealth.portfolio.application.port.out;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;

/** This service's own copy of market prices: the latest price of each ticker, and its history. */
public interface PriceProjectionStore {

    /**
     * Saves the price unless a newer one, or one of the same time, is already saved.
     *
     * @param observedAt null when the event had no time
     * @return the number of rows written, 0 or 1
     */
    int upsertLatest(String ticker, BigDecimal price, String currency, Instant observedAt);

    /** Adds a history row unless that ticker already has one for the same time. Returns 0 or 1. */
    int appendHistory(String ticker, BigDecimal price, String currency, Instant observedAt);

    Optional<StoredPrice> findLatest(String ticker);

    StoredPrice findHistory(String ticker, Instant observedAt);

    Optional<Quote> findQuote(String ticker);

    record StoredPrice(BigDecimal price, String currency, Instant observedAt) {}

    record Quote(BigDecimal price, String currency) {}
}
