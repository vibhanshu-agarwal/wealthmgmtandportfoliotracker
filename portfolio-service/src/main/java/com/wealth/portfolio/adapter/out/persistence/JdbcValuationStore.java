package com.wealth.portfolio.adapter.out.persistence;

import com.wealth.portfolio.application.port.out.AnalyticsQueryRow;
import com.wealth.portfolio.application.port.out.HoldingValuationRow;
import com.wealth.portfolio.application.port.out.ValuationStore;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;

@Component
public class JdbcValuationStore implements ValuationStore {

    /**
     * Single SQL query returning two row types:
     * <ul>
     *   <li>HOLDING — one row per holding; includes cost-basis fields and the best available
     *       reference price for 24h change, with its {@code observed_at} and a label column
     *       that distinguishes in-window (≈18–36h) from best-available-snapshot references.</li>
     *   <li>HISTORY — one row per (ticker, date) within the requested period.</li>
     * </ul>
     *
     * <h3>Reference selection strategy (Task 5.2)</h3>
     * <p>Two CTEs compete per ticker:
     * <ol>
     *   <li>{@code price_in_window} — the most-recent row in the ≈18–36h tolerance window
     *       (closest to 24h ago); labelled {@code WITHIN_24H_WINDOW}.</li>
     *   <li>{@code price_snapshot} — the most-recent row <em>before</em> the window, i.e.
     *       older than 36h; used as a fallback when no in-window row exists, labelled
     *       {@code SINCE_PREVIOUS_SNAPSHOT}.</li>
     * </ol>
     * <p>{@code COALESCE} prefers the in-window row. When neither exists the reference columns
     * are null and the change is reported as unavailable.
     *
     * <p>Cost-basis columns ({@code avg_cost_basis}, {@code cost_basis_currency}) are fetched
     * from {@code asset_holdings} for Task 5.1 real P&amp;L.
     */
    private static final String ANALYTICS_SQL = """
            WITH user_tickers AS (
                SELECT h.asset_ticker,
                       h.quantity,
                       h.avg_cost_basis,
                       h.cost_basis_currency,
                       mp.current_price,                               -- null when no market_prices row
                       mp.quote_currency,                              -- null when no market_prices row
                       mp.observed_at AS price_observed_at             -- UTC wall-clock; null when none
                FROM asset_holdings h
                JOIN portfolios p ON p.id = h.portfolio_id
                LEFT JOIN market_prices mp ON mp.ticker = h.asset_ticker
                WHERE p.user_id = ?
            ),
            price_in_window AS (
                SELECT DISTINCT ON (mph.ticker)
                       mph.ticker,
                       mph.price        AS price_ref,
                       mph.observed_at  AS price_ref_at,
                       'WITHIN_24H_WINDOW'::VARCHAR AS ref_label
                FROM market_price_history mph
                JOIN user_tickers ut ON ut.asset_ticker = mph.ticker
                WHERE mph.observed_at BETWEEN (now() AT TIME ZONE 'UTC') - INTERVAL '36 hours'
                                          AND (now() AT TIME ZONE 'UTC') - INTERVAL '18 hours'
                ORDER BY mph.ticker, mph.observed_at DESC
            ),
            price_snapshot AS (
                SELECT DISTINCT ON (mph.ticker)
                       mph.ticker,
                       mph.price        AS price_ref,
                       mph.observed_at  AS price_ref_at,
                       'SINCE_PREVIOUS_SNAPSHOT'::VARCHAR AS ref_label
                FROM market_price_history mph
                JOIN user_tickers ut ON ut.asset_ticker = mph.ticker
                WHERE mph.observed_at < (now() AT TIME ZONE 'UTC') - INTERVAL '36 hours'
                ORDER BY mph.ticker, mph.observed_at DESC
            ),
            best_ref AS (
                SELECT
                    COALESCE(w.ticker, s.ticker)             AS ticker,
                    COALESCE(w.price_ref,  s.price_ref)      AS price_24h_ago,
                    COALESCE(w.price_ref_at, s.price_ref_at) AS price_24h_ref_at,
                    COALESCE(w.ref_label,  s.ref_label)      AS ref_label
                FROM price_in_window w
                FULL OUTER JOIN price_snapshot s ON s.ticker = w.ticker
            )
            SELECT 'HOLDING'                   AS row_type,
                   ut.asset_ticker,
                   ut.quantity,
                   ut.current_price,
                   ut.quote_currency,
                   br.price_24h_ago,
                   br.price_24h_ref_at,
                   br.ref_label,
                   ut.avg_cost_basis,
                   ut.cost_basis_currency,
                   NULL::DATE                  AS history_date,
                   NULL::NUMERIC               AS history_price,
                   ut.price_observed_at        AS price_observed_at
            FROM user_tickers ut
            LEFT JOIN best_ref br ON br.ticker = ut.asset_ticker
            UNION ALL
            SELECT 'HISTORY'                   AS row_type,
                   mph.ticker                  AS asset_ticker,
                   NULL::NUMERIC               AS quantity,
                   NULL::NUMERIC               AS current_price,
                   ut.quote_currency,
                   NULL::NUMERIC               AS price_24h_ago,
                   NULL::TIMESTAMP             AS price_24h_ref_at,
                   NULL::VARCHAR               AS ref_label,
                   NULL::NUMERIC               AS avg_cost_basis,
                   NULL::VARCHAR               AS cost_basis_currency,
                   mph.observed_at::DATE        AS history_date,
                   mph.price                   AS history_price,
                   NULL::TIMESTAMP             AS price_observed_at
            FROM (
                -- One row per ticker per UTC day: the latest observation that day. Summing every
                -- row would count a day with N observations N times (rehearsal defect #6).
                -- observed_at holds UTC wall-clock (UtcTimestamps), so ::DATE is the UTC day and
                -- the window is anchored to UTC, not the session zone.
                SELECT DISTINCT ON (h.ticker, h.observed_at::DATE)
                       h.ticker, h.observed_at, h.price
                FROM market_price_history h
                WHERE h.ticker IN (SELECT asset_ticker FROM user_tickers)
                  AND h.observed_at >= (now() AT TIME ZONE 'UTC') - (? * INTERVAL '1 day')
                ORDER BY h.ticker, h.observed_at::DATE, h.observed_at DESC, h.id DESC
            ) mph
            JOIN user_tickers ut ON ut.asset_ticker = mph.ticker
            ORDER BY row_type, asset_ticker, history_date
            """;

    private final JdbcTemplate jdbcTemplate;

    public JdbcValuationStore(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public List<HoldingValuationRow> holdingRows(String userId) {
        return jdbcTemplate.query(
            """
                SELECT h.asset_ticker,
                       h.quantity,
                       mp.current_price,
                       mp.quote_currency,
                       mp.ticker IS NOT NULL AS price_row_present,
                       mp.observed_at
                FROM asset_holdings h
                JOIN portfolios p ON p.id = h.portfolio_id
                LEFT JOIN market_prices mp ON mp.ticker = h.asset_ticker
                WHERE p.user_id = ?
                """,
            (rs, i) -> {
              // UTC wall-clock column; read zone-independently (UtcTimestamps).
              Instant observed = UtcTimestamps.readUtc(rs, "observed_at");
              return new HoldingValuationRow(
                  rs.getString("asset_ticker"),
                  rs.getBigDecimal("quantity"),
                  rs.getBigDecimal("current_price"),
                  rs.getString("quote_currency"),
                  rs.getBoolean("price_row_present"),
                  observed);
            },
            userId);
    }

    @Override
    public List<AnalyticsQueryRow> analyticsRows(String userId, int periodDays) {
        return jdbcTemplate.query(
                ANALYTICS_SQL,
                (rs, i) -> {
                    Instant refAt = UtcTimestamps.readUtc(rs, "price_24h_ref_at");
                    return new AnalyticsQueryRow(
                            rs.getString("row_type"),
                            rs.getString("asset_ticker"),
                            rs.getBigDecimal("quantity"),
                            rs.getBigDecimal("current_price"),
                            rs.getString("quote_currency"),
                            rs.getBigDecimal("price_24h_ago"),
                            refAt,
                            rs.getString("ref_label"),
                            rs.getBigDecimal("avg_cost_basis"),
                            rs.getString("cost_basis_currency"),
                            rs.getString("history_date"),
                            rs.getBigDecimal("history_price"),
                            UtcTimestamps.readUtc(rs, "price_observed_at")
                    );
                },
                userId,
                periodDays
        );
    }
}
