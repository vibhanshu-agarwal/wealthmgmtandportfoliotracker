package com.wealth.market.adapter.out.persistence;

import com.wealth.market.TestContainerImages;
import com.wealth.market.application.port.out.PriceStore;
import com.wealth.market.application.port.out.PriceStore.SeededPrice;
import com.wealth.market.domain.AssetPrice;
import com.wealth.market.events.PriceUpdatedEvent;
import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mongodb.MongoDBContainer;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

@Tag("integration")
@SpringBootTest
@ActiveProfiles("local")
@Testcontainers
class MongoPriceStoreIT {

    private static final Instant OBSERVED = Instant.parse("2026-12-24T09:00:00Z");
    private static final Instant REFERENCE = OBSERVED.minus(Duration.ofHours(24));

    @Container
    @SuppressWarnings("resource")
    static final MongoDBContainer mongo = new MongoDBContainer(TestContainerImages.MONGO);

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.mongodb.uri", mongo::getReplicaSetUrl);
        registry.add("market.seed.enabled", () -> false);
        registry.add("market-data.refresh.enabled", () -> false);
    }

    @MockitoBean
    @SuppressWarnings("unused")
    KafkaTemplate<String, PriceUpdatedEvent> kafkaTemplate;

    @Autowired PriceStore store;
    @Autowired MongoTemplate mongoTemplate;

    @BeforeEach
    void emptyCollection() {
        mongoTemplate.getCollection("market_prices").deleteMany(new Document());
    }

    @Test
    void roundTripKeepsAllSixFields() {
        AssetPrice price = AssetPrice.restore(
                "AAPL", new BigDecimal("195.25"), "USD", OBSERVED, new BigDecimal("190.10"), REFERENCE);

        store.save(price);

        assertThat(store.find("AAPL")).get().usingRecursiveComparison().isEqualTo(price);
        assertThat(store.findAll()).singleElement().usingRecursiveComparison().isEqualTo(price);
        assertThat(store.findAll(List.of("AAPL", "MSFT"))).singleElement()
                .usingRecursiveComparison().isEqualTo(price);
    }

    /** The names are the stored format: older documents and the repair job depend on them. */
    @Test
    void storesTheSameFieldNamesAsBefore() {
        store.save(AssetPrice.restore(
                "AAPL", new BigDecimal("195.25"), "USD", OBSERVED, new BigDecimal("190.10"), REFERENCE));

        Document stored = mongoTemplate.getCollection("market_prices").find().first();

        assertThat(stored).containsOnlyKeys("_id", "currentPrice", "quoteCurrency", "updatedAt",
                "previousReferencePrice", "previousReferenceAt", "_class");
        assertThat(stored.getString("_id")).isEqualTo("AAPL");
        assertThat(stored.getString("_class")).isEqualTo(AssetPriceDocument.class.getName());
    }

    @Test
    void aPriceStoredWithoutValueOrTimeLoadsAsItAlwaysHas() {
        mongoTemplate.getCollection("market_prices").insertOne(new Document("_id", "SHELL"));

        AssetPrice shell = store.find("SHELL").orElseThrow();

        assertThat(shell.getCurrentPrice()).isNull();
        assertThat(shell.getUpdatedAt()).isCloseTo(Instant.now(), within(1, ChronoUnit.MINUTES));
        assertThat(shell.getPreviousReferencePrice()).isNull();
        assertThat(shell.getPreviousReferenceAt()).isNull();
    }

    @Test
    void seedingKeepsTheReferencePriceAndCountsWhatItChanged() {
        store.save(AssetPrice.restore(
                "AAPL", new BigDecimal("195.25"), "USD", OBSERVED, new BigDecimal("190.10"), REFERENCE));

        var outcome = store.seed(List.of(
                new SeededPrice("AAPL", new BigDecimal("200.00"), "USD", OBSERVED.plusSeconds(60)),
                new SeededPrice("MSFT", new BigDecimal("410.00"), "USD", OBSERVED.plusSeconds(60))));

        assertThat(outcome).isEqualTo(new PriceStore.SeedOutcome(1, 1, 1));
        assertThat(store.find("AAPL")).get().usingRecursiveComparison().isEqualTo(AssetPrice.restore(
                "AAPL", new BigDecimal("200.00"), "USD", OBSERVED.plusSeconds(60),
                new BigDecimal("190.10"), REFERENCE));
        assertThat(store.find("MSFT")).get().extracting(AssetPrice::getCurrentPrice)
                .isEqualTo(new BigDecimal("410.00"));
    }
}
