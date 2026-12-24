package com.wealth.market.application.service;

import com.wealth.market.InMemoryPriceEventOutbox;
import com.wealth.market.adapter.out.kafka.KafkaPriceEventPublisher;
import com.wealth.market.application.port.in.IncompleteRefreshException;
import com.wealth.market.application.port.out.PriceStore;
import com.wealth.catalog.CatalogEntry;
import com.wealth.catalog.LifecycleStatus;
import com.wealth.catalog.SupportedCatalog;
import com.wealth.market.application.port.out.ExternalMarketDataClient;
import com.wealth.market.application.port.out.FetchedPrices;
import com.wealth.market.domain.AssetPrice;
import com.wealth.market.events.PriceUpdatedEvent;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;


import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

import org.apache.kafka.common.errors.SerializationException;
import org.apache.kafka.common.errors.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MarketDataRefreshServiceTest {

    private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();

    private final InMemoryPriceEventOutbox outbox = new InMemoryPriceEventOutbox();

    private PriceStore priceStore;
    private ExternalMarketDataClient client;
    private SupportedCatalog supportedCatalog;
    private KafkaTemplate<String, PriceUpdatedEvent> kafkaTemplate;
    private MarketDataRefreshService refreshService;

    @BeforeEach
    void setUp() {
        priceStore = mock(PriceStore.class);
        client = mock(ExternalMarketDataClient.class);
        supportedCatalog = mock(SupportedCatalog.class);
        when(supportedCatalog.active()).thenReturn(
                List.of(
                        new CatalogEntry(
                                "AAPL",
                                "Apple",
                                List.of(),
                                "US_EQUITY",
                                "USD",
                                LifecycleStatus.ACTIVE)));
        when(priceStore.find("AAPL")).thenReturn(Optional.empty());

        @SuppressWarnings("unchecked")
        KafkaTemplate<String, PriceUpdatedEvent> template = mock(KafkaTemplate.class);
        kafkaTemplate = template;

        refreshService = newRefreshService(priceStore, client, supportedCatalog, kafkaTemplate);
    }

    private MarketDataRefreshService newRefreshService(PriceStore priceStore, ExternalMarketDataClient client,
            SupportedCatalog catalog, KafkaTemplate<String, PriceUpdatedEvent> kafkaTemplate) {
        return new MarketDataRefreshService(new PriceWriter(priceStore, outbox), client, catalog,
                new PriceEventRelay(outbox, outbox, new KafkaPriceEventPublisher(kafkaTemplate)), meterRegistry);
    }

    @Test
    void refreshFailsWhenKafkaWillNeverTakeAnEvent() {
        when(client.getLatestPrices(List.of("AAPL"))).thenReturn(new FetchedPrices(Map.of("AAPL", BigDecimal.valueOf(150)), 0));
        when(kafkaTemplate.send(eq("market-prices"), eq("AAPL"), any(PriceUpdatedEvent.class)))
                .thenThrow(new SerializationException("not serializable"));

        assertThatThrownBy(refreshService::refresh)
                .isInstanceOf(IncompleteRefreshException.class).hasMessageContaining("waiting=0 parked=1");

        assertThat(outbox.parked()).containsExactly(Map.entry("AAPL", "not serializable"));
    }

    @Test
    void refreshFailsButKeepsThePriceAndTheEventWhenKafkaIsDown() {
        when(client.getLatestPrices(List.of("AAPL"))).thenReturn(new FetchedPrices(Map.of("AAPL", BigDecimal.valueOf(150)), 0));
        when(kafkaTemplate.send(anyString(), anyString(), any(PriceUpdatedEvent.class)))
                .thenReturn(CompletableFuture.failedFuture(new TimeoutException("no broker")));

        assertThatThrownBy(refreshService::refresh)
                .isInstanceOf(IncompleteRefreshException.class).hasMessageContaining("waiting=1 parked=0");

        verify(priceStore).save(any(AssetPrice.class));
    }

    /** Yahoo and Kafka fail independently of each other: a bad day at Yahoo must not delay yesterday's events. */
    @Test
    void eventsOfAnEarlierRunAreSentEvenWhenYahooFails() {
        outbox.add(List.of(new PriceUpdatedEvent("MSFT", BigDecimal.valueOf(300))));
        when(client.getLatestPrices(List.of("AAPL"))).thenReturn(new FetchedPrices(Map.of(), 1));
        when(kafkaTemplate.send(eq("market-prices"), eq("MSFT"), any(PriceUpdatedEvent.class)))
                .thenReturn(CompletableFuture.completedFuture(mock(SendResult.class)));

        assertThatThrownBy(refreshService::refresh)
                .isInstanceOf(IncompleteRefreshException.class).hasMessageContaining("1 batch(es) failed at Yahoo");

        assertThat(outbox.waiting()).isZero();
        assertThat(meterRegistry.counter("market.data.refresh.outcome", "result", "provider_error").count()).isEqualTo(1.0);
    }

    @Test
    void aFailureAtYahooIsCountedEvenWhenKafkaFailsToo() {
        outbox.add(List.of(new PriceUpdatedEvent("MSFT", BigDecimal.valueOf(300))));
        when(client.getLatestPrices(List.of("AAPL"))).thenReturn(new FetchedPrices(Map.of(), 1));
        when(kafkaTemplate.send(eq("market-prices"), eq("MSFT"), any(PriceUpdatedEvent.class)))
                .thenReturn(CompletableFuture.failedFuture(new TimeoutException("no broker")));

        assertThatThrownBy(refreshService::refresh).isInstanceOf(IncompleteRefreshException.class);

        assertThat(meterRegistry.counter("market.data.refresh.outcome", "result", "provider_error").count()).isEqualTo(1.0);
    }

    @Test
    void resolveTrackedTickers_returnsSupportedCatalogActive_onlyAndDoesNotTouchMongo() {
        SupportedCatalog catalog = SupportedCatalog.load();

        // Ensure we have at least one deprecated symbol to validate exclusion.
        String deprecatedTicker =
                catalog.all().stream()
                        .filter(e -> e.lifecycleStatus() == LifecycleStatus.DEPRECATED)
                        .map(CatalogEntry::ticker)
                        .findFirst()
                        .orElseThrow(() -> new AssertionError("expected at least one deprecated ticker"));

        PriceStore priceStore = mock(PriceStore.class);
        ExternalMarketDataClient external = mock(ExternalMarketDataClient.class);
        KafkaTemplate<String, PriceUpdatedEvent> template = mock(KafkaTemplate.class);

        MarketDataRefreshService service =
                newRefreshService(priceStore, external, catalog, template);

        var tickers = service.resolveTrackedTickers();
        var expected =
                catalog.active().stream()
                        .map(CatalogEntry::ticker)
                        .filter(t -> t != null && !t.isBlank())
                        .map(String::trim)
                        .toList();

        assertThat(tickers).containsExactlyElementsOf(expected);
        assertThat(tickers).doesNotContain(deprecatedTicker);
        org.mockito.Mockito.verifyNoInteractions(priceStore);
    }

    @Test
    void refreshProcessesCatalogTickerWhenMongoDocumentMissing() {
        String ticker = "AAPL";

        PriceStore priceStore = mock(PriceStore.class);
        ExternalMarketDataClient external = mock(ExternalMarketDataClient.class);
        KafkaTemplate<String, PriceUpdatedEvent> template = mock(KafkaTemplate.class);

        var entry =
                new CatalogEntry(
                        ticker, "Apple", List.of(), "US_EQUITY", "USD", LifecycleStatus.ACTIVE);
        SupportedCatalog supportedCatalog = mock(SupportedCatalog.class);
        when(supportedCatalog.active()).thenReturn(List.of(entry));

        when(priceStore.find(ticker)).thenReturn(Optional.empty());
        when(external.getLatestPrices(List.of(ticker)))
                .thenReturn(new FetchedPrices(Map.of(ticker, BigDecimal.valueOf(150)), 0));
        when(template.send(eq("market-prices"), eq(ticker), org.mockito.ArgumentMatchers.any(PriceUpdatedEvent.class)))
                .thenReturn(CompletableFuture.completedFuture(mock(SendResult.class)));

        MarketDataRefreshService service =
                newRefreshService(priceStore, external, supportedCatalog, template);

        service.refresh();

        org.mockito.Mockito.verify(priceStore).save(org.mockito.ArgumentMatchers.any(AssetPrice.class));
        org.mockito.Mockito.verify(template).send(
                eq("market-prices"),
                eq(ticker),
                org.mockito.ArgumentMatchers.any(PriceUpdatedEvent.class));
    }

    /**
     * Rehearsal defect #2: Yahoo moved Uniswap to UNI7083-USD and now serves another token under
     * UNI-USD. The job asks for the provider symbol and publishes under the catalog ticker; a
     * price the provider returns for the old symbol is never used.
     */
    @Test
    void requestsProviderSymbolsAndPublishesUnderTheCatalogTicker() {
        PriceStore priceStore = mock(PriceStore.class);
        ExternalMarketDataClient external = mock(ExternalMarketDataClient.class);
        @SuppressWarnings("unchecked")
        KafkaTemplate<String, PriceUpdatedEvent> template = mock(KafkaTemplate.class);
        SupportedCatalog catalog = mock(SupportedCatalog.class);
        when(catalog.active()).thenReturn(List.of(
                new CatalogEntry("UNI-USD", "Uniswap", List.of(), "CRYPTO", "USD", LifecycleStatus.ACTIVE),
                new CatalogEntry("AAPL", "Apple", List.of(), "US_EQUITY", "USD", LifecycleStatus.ACTIVE)));
        when(catalog.providerSymbol("UNI-USD")).thenReturn("UNI7083-USD");
        when(catalog.providerSymbol("AAPL")).thenReturn("AAPL");
        when(priceStore.find(anyString())).thenReturn(Optional.empty());
        when(external.getLatestPrices(List.of("UNI7083-USD", "AAPL"))).thenReturn(new FetchedPrices(Map.of(
                "UNI7083-USD", new BigDecimal("9.2372"),
                "UNI-USD", new BigDecimal("0.0002"), // another token under the old symbol
                "AAPL", BigDecimal.valueOf(150)), 0));
        when(template.send(eq("market-prices"), anyString(), any(PriceUpdatedEvent.class)))
                .thenReturn(CompletableFuture.completedFuture(mock(SendResult.class)));

        newRefreshService(priceStore, external, catalog, template).refresh();

        org.mockito.ArgumentCaptor<PriceUpdatedEvent> events = org.mockito.ArgumentCaptor.forClass(PriceUpdatedEvent.class);
        verify(template, org.mockito.Mockito.times(2)).send(eq("market-prices"), anyString(), events.capture());
        Map<String, BigDecimal> published = new java.util.HashMap<>();
        events.getAllValues().forEach(e -> published.put(e.ticker(), e.newPrice()));
        assertThat(published).containsOnlyKeys("UNI-USD", "AAPL");
        assertThat(published.get("UNI-USD")).isEqualByComparingTo("9.2372");
        assertThat(published.get("AAPL")).isEqualByComparingTo("150");
    }

    @Test
    void aTickerWhoseProviderSymbolIsNotQuotedIsSkipped() {
        PriceStore priceStore = mock(PriceStore.class);
        ExternalMarketDataClient external = mock(ExternalMarketDataClient.class);
        @SuppressWarnings("unchecked")
        KafkaTemplate<String, PriceUpdatedEvent> template = mock(KafkaTemplate.class);
        SupportedCatalog catalog = mock(SupportedCatalog.class);
        when(catalog.active()).thenReturn(List.of(
                new CatalogEntry("UNI-USD", "Uniswap", List.of(), "CRYPTO", "USD", LifecycleStatus.ACTIVE)));
        when(catalog.providerSymbol("UNI-USD")).thenReturn("UNI7083-USD");
        // Only the old symbol is quoted: that is another token, so nothing is published.
        when(external.getLatestPrices(List.of("UNI7083-USD")))
                .thenReturn(new FetchedPrices(Map.of("UNI-USD", new BigDecimal("0.0002")), 0));

        assertThatThrownBy(newRefreshService(priceStore, external, catalog, template)::refresh)
                .isInstanceOf(IncompleteRefreshException.class).hasMessage("no price was updated");

        org.mockito.Mockito.verifyNoInteractions(template);
        assertThat(meterRegistry.counter("market.data.refresh.tickers", "outcome", "skipped").count()).isEqualTo(1.0);
    }

    @Test
    void aFailedBatchFailsTheRunAfterTheGoodPricesAreSavedAndSent() {
        trackAppleAndMicrosoft();
        when(client.getLatestPrices(List.of("AAPL", "MSFT")))
                .thenReturn(new FetchedPrices(Map.of("AAPL", BigDecimal.valueOf(150)), 1));

        assertThatThrownBy(refreshService::refresh)
                .isInstanceOf(IncompleteRefreshException.class).hasMessage("1 batch(es) failed at Yahoo");

        verify(kafkaTemplate).send(eq("market-prices"), eq("AAPL"), any(PriceUpdatedEvent.class));
        assertThat(meterRegistry.counter("market.data.refresh.outcome", "result", "incomplete").count()).isEqualTo(1.0);
    }

    @Test
    void aTickerThatCannotBeSavedFailsTheRunButNotTheOthers() {
        trackAppleAndMicrosoft();
        when(client.getLatestPrices(List.of("AAPL", "MSFT"))).thenReturn(new FetchedPrices(
                Map.of("AAPL", BigDecimal.valueOf(150), "MSFT", BigDecimal.valueOf(300)), 0));
        when(priceStore.find("AAPL")).thenThrow(new IllegalStateException("no MongoDB"));

        assertThatThrownBy(refreshService::refresh)
                .isInstanceOf(IncompleteRefreshException.class).hasMessage("1 ticker(s) could not be saved");

        verify(kafkaTemplate).send(eq("market-prices"), eq("MSFT"), any(PriceUpdatedEvent.class));
    }

    @Test
    void aTickerWithoutAPriceDoesNotFailTheRun() {
        trackAppleAndMicrosoft();
        when(client.getLatestPrices(List.of("AAPL", "MSFT")))
                .thenReturn(new FetchedPrices(Map.of("AAPL", BigDecimal.valueOf(150)), 0));

        refreshService.refresh();

        assertThat(meterRegistry.counter("market.data.refresh.outcome", "result", "completed").count()).isEqualTo(1.0);
    }

    private void trackAppleAndMicrosoft() {
        when(supportedCatalog.active()).thenReturn(List.of(
                new CatalogEntry("AAPL", "Apple", List.of(), "US_EQUITY", "USD", LifecycleStatus.ACTIVE),
                new CatalogEntry("MSFT", "Microsoft", List.of(), "US_EQUITY", "USD", LifecycleStatus.ACTIVE)));
        when(kafkaTemplate.send(eq("market-prices"), anyString(), any(PriceUpdatedEvent.class)))
                .thenReturn(CompletableFuture.completedFuture(mock(SendResult.class)));
    }
}
