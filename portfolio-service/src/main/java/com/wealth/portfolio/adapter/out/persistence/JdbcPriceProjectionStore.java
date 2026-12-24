package com.wealth.portfolio.adapter.out.persistence;

import com.wealth.portfolio.application.port.out.PriceProjectionStore;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Times are bound as UTC wall-clock values, independent of the JVM zone (see {@link UtcTimestamps}). */
@Component
public class JdbcPriceProjectionStore implements PriceProjectionStore {

    private static final String UPSERT_SQL =
            """
            INSERT INTO market_prices (ticker, current_price, quote_currency, observed_at, updated_at)
            VALUES (?, ?, ?, ?, now() AT TIME ZONE 'UTC')
            ON CONFLICT (ticker) DO UPDATE
               SET current_price  = EXCLUDED.current_price,
                   quote_currency = EXCLUDED.quote_currency,
                   observed_at    = EXCLUDED.observed_at,
                   updated_at     = EXCLUDED.updated_at
             WHERE market_prices.observed_at IS NULL
                OR EXCLUDED.observed_at > market_prices.observed_at
            """;

    private static final String HISTORY_INSERT_SQL =
            """
            INSERT INTO market_price_history (ticker, quote_currency, price, observed_at)
            VALUES (?, ?, ?, ?)
            ON CONFLICT (ticker, observed_at) DO NOTHING
            """;

    private final JdbcTemplate jdbcTemplate;

    public JdbcPriceProjectionStore(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public int upsertLatest(String ticker, BigDecimal price, String currency, Instant observedAt) {
        return jdbcTemplate.update(
                UPSERT_SQL, ticker, price, currency, UtcTimestamps.toUtc(observedAt));
    }

    @Override
    public int appendHistory(String ticker, BigDecimal price, String currency, Instant observedAt) {
        return jdbcTemplate.update(
                HISTORY_INSERT_SQL, ticker, currency, price, UtcTimestamps.toUtc(observedAt));
    }

    @Override
    public Optional<StoredPrice> findLatest(String ticker) {
        return jdbcTemplate.query(
                        """
                        SELECT current_price, quote_currency, observed_at
                          FROM market_prices
                         WHERE ticker = ?
                        """,
                        (rs, i) -> new StoredPrice(
                                rs.getBigDecimal("current_price"),
                                rs.getString("quote_currency"),
                                UtcTimestamps.readUtc(rs, "observed_at")),
                        ticker)
                .stream()
                .findFirst();
    }

    @Override
    public StoredPrice findHistory(String ticker, Instant observedAt) {
        Map<String, Object> stored =
                jdbcTemplate.queryForMap(
                        """
                        SELECT price, quote_currency
                          FROM market_price_history
                         WHERE ticker = ? AND observed_at = ?
                        """,
                        ticker,
                        UtcTimestamps.toUtc(observedAt));
        return new StoredPrice(
                (BigDecimal) stored.get("price"), (String) stored.get("quote_currency"), observedAt);
    }

    @Override
    public Optional<Quote> findQuote(String ticker) {
        List<Map<String, Object>> rows =
                jdbcTemplate.queryForList(
                        "SELECT current_price, quote_currency FROM market_prices WHERE ticker = ?",
                        ticker);
        if (rows.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new Quote(
                (BigDecimal) rows.getFirst().get("current_price"),
                (String) rows.getFirst().get("quote_currency")));
    }
}
