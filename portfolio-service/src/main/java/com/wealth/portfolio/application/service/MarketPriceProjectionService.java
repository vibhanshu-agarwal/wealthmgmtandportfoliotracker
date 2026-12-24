package com.wealth.portfolio.application.service;

import com.wealth.portfolio.application.port.out.PriceProjectionStore.StoredPrice;
import com.wealth.portfolio.application.port.out.PriceProjectionStore;
import com.wealth.portfolio.application.port.in.ProjectPrice;
import com.wealth.catalog.CatalogEntry;
import com.wealth.catalog.SupportedCatalog;
import com.wealth.market.events.PriceUpdatedEvent;
import com.wealth.portfolio.domain.ObservationConflictException;
import com.wealth.portfolio.domain.RejectedPriceEventException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;

/**
 * Maintains the portfolio-service read model of latest market prices.
 *
 * <p>Price, quote currency, and observation timestamp are one tuple: the upsert writes all three
 * or none of them. Observation identity is truncated to milliseconds once and bound to both
 * {@code market_prices} and {@code market_price_history}.
 */
@Service
public class MarketPriceProjectionService implements ProjectPrice {

    private static final Logger log = LoggerFactory.getLogger(MarketPriceProjectionService.class);

    private final PriceProjectionStore prices;
    private final SupportedCatalog catalog;
    private final boolean rejectUnsupportedEvents;
    private final PriceProjectionSignals signals;

    public MarketPriceProjectionService(
            PriceProjectionStore prices,
            SupportedCatalog catalog,
            @Value("${app.catalog.reject-unsupported-events:true}") boolean rejectUnsupportedEvents,
            PriceProjectionSignals signals) {
        this.prices = prices;
        this.catalog = catalog;
        this.rejectUnsupportedEvents = rejectUnsupportedEvents;
        this.signals = signals;
    }

    @Override
    @Transactional
    public int upsertLatestPrice(PriceUpdatedEvent event) {
        Instant observedAt =
                event.observedAt() == null ? null : event.observedAt().truncatedTo(ChronoUnit.MILLIS);
        String currency = normalizeCurrency(event.ticker(), event.quoteCurrency());
        if (currency == null) {
            return 0;
        }

        if (observedAt == null) {
            signals.undatedEvent(event.ticker());
        }

        int rows = prices.upsertLatest(event.ticker(), event.newPrice(), currency, observedAt);

        if (rows == 0 && observedAt != null) {
            disambiguateZeroRowResult(event.ticker(), event.newPrice(), currency, observedAt);
        }

        if (observedAt != null) {
            appendHistory(event.ticker(), currency, event.newPrice(), observedAt);
        }

        if (rows > 0) {
            log.info("Market price projection updated for ticker {} -> {}", event.ticker(), event.newPrice());
        } else {
            log.debug(
                    "Market price projection skipped for ticker {} at {}", event.ticker(), observedAt);
        }
        return rows;
    }

    /**
     * Returns the currency to persist, or {@code null} when the write is skipped under a closed gate.
     */
    private String normalizeCurrency(String ticker, String incomingCurrency) {
        Optional<CatalogEntry> entry = catalog.find(ticker);
        boolean absent = entry.isEmpty();

        if (incomingCurrency == null) {
            if (entry.isPresent()) {
                return entry.get().quoteCurrency();
            }
            return gatedReject(
                    ticker, RejectedPriceEventException.Reason.CURRENCY_UNRESOLVABLE, null);
        }

        if (absent) {
            return gatedReject(
                    ticker, RejectedPriceEventException.Reason.TICKER_ABSENT, incomingCurrency);
        }

        if (!incomingCurrency.equals(entry.get().quoteCurrency())) {
            return gatedReject(
                    ticker, RejectedPriceEventException.Reason.CURRENCY_MISMATCH, incomingCurrency);
        }
        return incomingCurrency;
    }

    /**
     * Gate on: reject and surface. Gate off: count the would-be rejection. Unresolvable
     * currency cannot be persisted without inventing {@code USD}, so {@code fallbackWhenGateOff}
     * is {@code null} and the write is skipped.
     */
    private String gatedReject(
            String ticker, RejectedPriceEventException.Reason reason, String fallbackWhenGateOff) {
        if (rejectUnsupportedEvents) {
            throw new RejectedPriceEventException(ticker, reason);
        }
        signals.discardedUnsupported(reason.name(), ticker);
        return fallbackWhenGateOff;
    }

    private void disambiguateZeroRowResult(
            String ticker, BigDecimal incomingPrice, String incomingCurrency, Instant incomingObservedAt) {
        Optional<StoredPrice> latest = prices.findLatest(ticker);
        if (latest.isEmpty()) {
            return;
        }
        StoredPrice stored = latest.get();
        if (stored.observedAt() == null || !stored.observedAt().equals(incomingObservedAt)) {
            return;
        }
        BigDecimal storedPrice = stored.price();
        String storedCurrency = stored.currency();
        boolean identical =
                storedPrice.compareTo(incomingPrice) == 0 && incomingCurrency.equals(storedCurrency);
        if (identical) {
            log.debug("Idempotent latest-row skip for ticker {} at {}", ticker, incomingObservedAt);
            return;
        }
        throw new ObservationConflictException(
                ticker,
                "equal observed_at " + incomingObservedAt + " with conflicting payload");
    }

    private void appendHistory(
            String ticker, String currency, BigDecimal price, Instant observedAt) {
        int historyRows = prices.appendHistory(ticker, price, currency, observedAt);
        if (historyRows > 0) {
            log.debug("History row appended for ticker {} at {}", ticker, observedAt);
            return;
        }
        StoredPrice stored = prices.findHistory(ticker, observedAt);
        boolean identical =
                stored.price().compareTo(price) == 0 && currency.equals(stored.currency());
        if (identical) {
            log.debug("Idempotent history skip for ticker {} at {}", ticker, observedAt);
            return;
        }
        throw new ObservationConflictException(
                ticker, "history key conflict at " + observedAt);
    }
}
