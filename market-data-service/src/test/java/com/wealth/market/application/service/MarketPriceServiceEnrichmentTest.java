package com.wealth.market.application.service;

import com.wealth.market.InMemoryPriceEventOutbox;
import com.wealth.market.application.port.out.PriceStore;
import com.wealth.market.domain.AssetPrice;
import com.wealth.market.events.PriceUpdatedEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/**
 * Unit tests for {@link MarketPriceService} — Wave 2 enrichment.
 *
 * <p>Validates:
 * <ul>
 *   <li>Task 2.2: enriched event carries quoteCurrency, observedAt, and reference fields.</li>
 *   <li>Task 2.5: change null when no prior reference exists (first update).</li>
 *   <li>Task 2.5: reference populated on subsequent update.</li>
 *   <li>Legacy 2-arg overload still works (backward compat).</li>
 * </ul>
 */
class MarketPriceServiceEnrichmentTest {

    private final InMemoryPriceEventOutbox outbox = new InMemoryPriceEventOutbox();
    private PriceStore priceStore;
    private MarketPriceService service;

    @BeforeEach
    void setUp() {
        priceStore = mock(PriceStore.class);
        service = new MarketPriceService(priceStore, new PriceWriter(priceStore, outbox));
    }

    // ── First update: no prior price → reference fields null ─────────────────

    @Test
    void firstUpdate_noPriorPrice_eventHasNullReference() {
        AssetPrice shell = new AssetPrice("AAPL", null);
        shell.setQuoteCurrency("USD");
        when(priceStore.find("AAPL")).thenReturn(Optional.of(shell));

        service.updatePrice("AAPL", new BigDecimal("195.00"), "USD");

        assertThat(outbox.added()).hasSize(1);
        PriceUpdatedEvent event = outbox.added().getFirst();

        assertThat(event.ticker()).isEqualTo("AAPL");
        assertThat(event.newPrice()).isEqualByComparingTo("195.00");
        assertThat(event.quoteCurrency()).isEqualTo("USD");
        assertThat(event.observedAt()).isNotNull();
        // No prior price → reference must be null (not fabricated).
        assertThat(event.previousReferencePrice()).isNull();
        assertThat(event.previousReferenceAt()).isNull();
    }

    // ── Subsequent update: prior price rolls to reference ────────────────────

    @Test
    void subsequentUpdate_priorPriceExists_eventHasReference() {
        AssetPrice existing = new AssetPrice("AAPL", new BigDecimal("190.00"));
        existing.setQuoteCurrency("USD");
        when(priceStore.find("AAPL")).thenReturn(Optional.of(existing));

        service.updatePrice("AAPL", new BigDecimal("195.00"), "USD");

        assertThat(outbox.added()).hasSize(1);
        PriceUpdatedEvent event = outbox.added().getFirst();

        assertThat(event.previousReferencePrice()).isEqualByComparingTo("190.00");
        assertThat(event.previousReferenceAt()).isNotNull();
    }

    // ── Currency is populated from argument ──────────────────────────────────

    @Test
    void updatePrice_withCurrency_eventCarriesCurrency() {
        when(priceStore.find("RELIANCE.NS")).thenReturn(Optional.empty());

        service.updatePrice("RELIANCE.NS", new BigDecimal("2850.00"), "INR");

        assertThat(outbox.added()).hasSize(1);

        assertThat(outbox.added().getFirst().quoteCurrency()).isEqualTo("INR");
    }

    // ── Unchanged price: still publishes a new observation (idempotency by timestamp) ──

    @Test
    void unchangedPrice_stillPublishesEvent() {
        AssetPrice existing = new AssetPrice("BTC-USD", new BigDecimal("67000.00"));
        existing.setQuoteCurrency("USD");
        when(priceStore.find("BTC-USD")).thenReturn(Optional.of(existing));

        service.updatePrice("BTC-USD", new BigDecimal("67000.00"), "USD");

        assertThat(outbox.added()).hasSize(1);
        PriceUpdatedEvent event = outbox.added().getFirst();

        // Even with unchanged price, reference is rolled and event is published.
        assertThat(event.previousReferencePrice()).isEqualByComparingTo("67000.00");
        assertThat(event.newPrice()).isEqualByComparingTo("67000.00");
    }

    // ── Legacy 2-arg overload compiles and works ──────────────────────────────

    @Test
    void legacyOverload_withoutCurrency_stillPublishesEvent() {
        when(priceStore.find("MSFT")).thenReturn(Optional.empty());

        // Legacy call site — no currency.
        service.updatePrice("MSFT", new BigDecimal("415.00"));

        assertThat(outbox.added()).hasSize(1);

        assertThat(outbox.added().getFirst().ticker()).isEqualTo("MSFT");
        assertThat(outbox.added().getFirst().newPrice()).isEqualByComparingTo("415.00");
    }
}
