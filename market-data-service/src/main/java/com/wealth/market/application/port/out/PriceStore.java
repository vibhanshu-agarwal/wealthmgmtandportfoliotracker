package com.wealth.market.application.port.out;

import com.wealth.market.domain.AssetPrice;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/** Keeps the latest known price of each ticker. */
public interface PriceStore {

    Optional<AssetPrice> find(String ticker);

    List<AssetPrice> findAll();

    List<AssetPrice> findAll(Collection<String> tickers);

    void save(AssetPrice price);

    /** Inserts or updates only price, currency and time, so an existing reference price is kept. */
    SeedOutcome seed(List<SeededPrice> prices);

    record SeededPrice(String ticker, BigDecimal price, String quoteCurrency, Instant updatedAt) {}

    record SeedOutcome(int upserts, int modified, int matched) {}
}
