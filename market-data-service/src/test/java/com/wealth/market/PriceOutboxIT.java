package com.wealth.market;

import static java.util.concurrent.CompletableFuture.supplyAsync;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.bson.Document;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.AdditionalAnswers;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.serializer.JacksonJsonDeserializer;
import org.springframework.kafka.support.serializer.JacksonJsonSerializer;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.IllegalTransactionStateException;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.ConfluentKafkaContainer;
import org.testcontainers.mongodb.MongoDBContainer;

import com.wealth.market.adapter.out.kafka.KafkaPriceEventPublisher;
import com.wealth.market.application.port.in.RelayPriceEvents;
import com.wealth.market.application.port.in.RelayPriceEvents.RelayResult;
import com.wealth.market.application.port.out.PriceEventOutbox;
import com.wealth.market.application.port.out.PriceEventOutbox.PendingEvent;
import com.wealth.market.application.port.out.PriceEventPublisher;
import com.wealth.market.application.port.out.PriceStore;
import com.wealth.market.application.port.out.PriceStore.SeededPrice;
import com.wealth.market.application.port.out.RelayLease;
import com.wealth.market.application.service.PriceEventRelay;
import com.wealth.market.application.service.PriceWriter;
import com.wealth.market.domain.AssetPrice;
import com.wealth.market.events.PriceUpdatedEvent;

/** The outbox against a real MongoDB and a real Kafka (ADR-007). */
@Tag("integration")
@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = {
        "spring.kafka.producer.value-serializer=org.springframework.kafka.support.serializer.JacksonJsonSerializer",
        "market.seed.enabled=false",
        "management.tracing.export.enabled=false",
        "management.otlp.metrics.export.enabled=false"
})
class PriceOutboxIT {

    private static final Instant NOW = Instant.parse("2026-12-24T09:00:00.123Z");

    @Container
    static final MongoDBContainer mongo = TestContainerImages.mongo();

    @Container
    static final ConfluentKafkaContainer kafka = new ConfluentKafkaContainer(TestContainerImages.KAFKA);

    @DynamicPropertySource
    static void containers(DynamicPropertyRegistry registry) {
        registry.add("spring.mongodb.uri", mongo::getReplicaSetUrl);
        registry.add("spring.kafka.bootstrap-servers", kafka::getBootstrapServers);
    }

    @Autowired PriceWriter priceWriter;
    @Autowired PriceStore priceStore;
    @Autowired PriceEventOutbox outbox;
    @Autowired RelayLease lease;
    @Autowired PriceEventPublisher publisher;
    @Autowired RelayPriceEvents relay;
    @Autowired MongoTemplate mongoTemplate;

    @BeforeEach
    @AfterEach
    void emptyCollections() {
        for (String collection : List.of("market_prices", "outbox_events", "outbox_relay_lease")) {
            mongoTemplate.getCollection(collection).deleteMany(new Document());
        }
        for (String collection : List.of("market_prices", "outbox_events")) {
            refuseWrites(collection, new Document());
        }
    }

    // ── A price and its event are stored together or not at all ──────────────

    @Test
    void aFailedEventLeavesNoPrice() {
        refuseWrites("outbox_events", new Document("key", new Document("$ne", "ATOMIC")));

        assertThatThrownBy(() -> priceWriter.record("ATOMIC", new BigDecimal("1.00"), "USD"))
                .hasMessageContaining("Document failed validation");
        assertThatThrownBy(() -> priceWriter.seed(seedPrices("SEED1", "ATOMIC"), seedEvents("SEED1", "ATOMIC")))
                .hasMessageContaining("Document failed validation");

        assertThat(priceStore.findAll()).isEmpty();
        assertThat(outbox.waiting()).isZero();
    }

    @Test
    void aFailedPriceLeavesNoEvent() {
        refuseWrites("market_prices", new Document("_id", new Document("$ne", "ATOMIC")));

        assertThatThrownBy(() -> priceWriter.record("ATOMIC", new BigDecimal("1.00"), "USD"))
                .hasMessageContaining("Document failed validation");
        assertThatThrownBy(() -> priceWriter.seed(seedPrices("SEED1", "ATOMIC"), seedEvents("SEED1", "ATOMIC")))
                .hasMessageContaining("Document failed validation");

        assertThat(priceStore.findAll()).isEmpty();
        assertThat(outbox.waiting()).isZero();
    }

    @Test
    void addingOutsideATransactionFails() {
        assertThatThrownBy(() -> outbox.add(seedEvents("AAPL")))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    @Test
    void anEventKeepsItsScaleAndTime() {
        priceWriter.record("BTC-USD", new BigDecimal("67000.10"), "USD");
        AssetPrice first = priceStore.find("BTC-USD").orElseThrow();
        relay.relay();
        priceWriter.record("BTC-USD", new BigDecimal("67000.00"), null);
        AssetPrice second = priceStore.find("BTC-USD").orElseThrow();

        PriceUpdatedEvent expected = new PriceUpdatedEvent("BTC-USD", new BigDecimal("67000.00"), "USD",
                second.getUpdatedAt(), new BigDecimal("67000.10"), first.getUpdatedAt());
        assertThat(outbox.nextWave()).extracting(PendingEvent::event).containsExactly(expected);

        relay.relay();
        assertThat(published().get("BTC-USD")).last().isEqualTo(expected);
    }

    // ── Every event reaches Kafka, in the order of its ticker ────────────────

    @Test
    void twoEventsOfOneTickerLeaveInOrder() {
        String[] tickers = tickers("PAIR", 20);
        priceWriter.seed(seedPrices(tickers), seedEvents(tickers));

        assertThat(outbox.nextWave()).hasSize(20)
                .allSatisfy(pending -> assertThat(pending.event().observedAt()).isBefore(NOW));
        assertThat(relay.relay()).isEqualTo(new RelayResult(40, 0, 0));

        assertEachPublishedOnceAndInOrder(tickers);
    }

    @Test
    void kafkaDownThenBack() {
        priceWriter.record("DOWN", new BigDecimal("1.00"), "USD");
        priceWriter.record("DOWN", new BigDecimal("2.00"), "USD");

        var unreachable = new DefaultKafkaProducerFactory<String, PriceUpdatedEvent>(
                Map.of(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, "localhost:1", ProducerConfig.MAX_BLOCK_MS_CONFIG, 1000),
                new StringSerializer(), new JacksonJsonSerializer<>());
        try {
            var noKafka = new KafkaPriceEventPublisher(new KafkaTemplate<>(unreachable));
            assertThat(new PriceEventRelay(outbox, lease, noKafka).relay()).isEqualTo(new RelayResult(0, 0, 2));
        } finally {
            unreachable.destroy();
        }
        assertThat(relay.relay()).isEqualTo(new RelayResult(2, 0, 0));

        assertThat(published().get("DOWN")).extracting(PriceUpdatedEvent::newPrice)
                .containsExactly(new BigDecimal("1.00"), new BigDecimal("2.00"));
    }

    @Test
    void crashBetweenSendAndMark() {
        priceWriter.record("CRASH", new BigDecimal("1.00"), "USD");
        PriceEventOutbox crashing = mock(PriceEventOutbox.class, AdditionalAnswers.delegatesTo(outbox));
        doThrow(new IllegalStateException("crash")).when(crashing).markSent(any());

        assertThatThrownBy(() -> new PriceEventRelay(crashing, lease, publisher).relay()).hasMessage("crash");
        assertThat(relay.relay()).isEqualTo(new RelayResult(1, 0, 0));

        assertThat(published().get("CRASH")).as("sent twice, never lost").hasSize(2);
    }

    @Test
    void twoRelaysAtOnce() {
        String[] tickers = tickers("RACE", 25);
        priceWriter.seed(seedPrices(tickers), seedEvents(tickers));

        var first = supplyAsync(() -> new PriceEventRelay(outbox, lease, publisher).relay());
        var second = supplyAsync(() -> new PriceEventRelay(outbox, lease, publisher).relay());

        assertThat(first.join().sent() + second.join().sent()).isEqualTo(50);
        assertEachPublishedOnceAndInOrder(tickers);
    }

    // ── The lease ────────────────────────────────────────────────────────────

    @Test
    void aDeadRelaysLeaseExpires() {
        assertThat(lease.acquire("dead", Duration.ofSeconds(1))).isTrue();
        assertThat(lease.acquire("next", Duration.ofMinutes(1))).isFalse();

        await().atMost(Duration.ofSeconds(10))
                .untilAsserted(() -> assertThat(lease.acquire("next", Duration.ofMinutes(1))).isTrue());
        assertThat(lease.acquire("dead", Duration.ofMinutes(1))).as("the old owner cannot renew it").isFalse();
    }

    @Test
    void onlyTheOwnerRenewsAndReleasesTheLease() {
        assertThat(lease.acquire("owner", Duration.ofMinutes(1))).isTrue();
        assertThat(lease.acquire("owner", Duration.ofMinutes(1))).isTrue();

        lease.release("other");
        assertThat(lease.acquire("other", Duration.ofMinutes(1))).isFalse();
        lease.release("owner");
        assertThat(lease.acquire("other", Duration.ofMinutes(1))).isTrue();
    }

    /** Only sent events have a {@code sentAt}, so MongoDB never deletes a waiting or a parked one. */
    @Test
    void onlySentEventsExpire() {
        priceWriter.record("SENT", new BigDecimal("1.00"), "USD");
        relay.relay();
        priceWriter.record("PARKED", new BigDecimal("1.00"), "USD");
        outbox.park(outbox.nextWave().getFirst().id(), "too large");
        priceWriter.record("WAITING", new BigDecimal("1.00"), "USD");

        assertThat(mongoTemplate.getCollection("outbox_events").listIndexes())
                .anySatisfy(index -> {
                    assertThat(index.get("key")).isEqualTo(new Document("sentAt", 1));
                    assertThat(index.get("expireAfterSeconds", Number.class).longValue()).isEqualTo(7 * 24 * 3600);
                });
        assertThat(mongoTemplate.getCollection("outbox_events")
                .find(new Document("sentAt", new Document("$exists", true))))
                .extracting(document -> document.getString("key")).containsExactly("SENT");
    }

    // ── Helpers ──────────────────────────────────────────────────────────────

    /** Lets MongoDB itself refuse a write, so the test needs no fake. An empty rule accepts everything. */
    private void refuseWrites(String collection, Document rule) {
        if (!mongoTemplate.collectionExists(collection)) {
            mongoTemplate.createCollection(collection);
        }
        mongoTemplate.getDb().runCommand(new Document("collMod", collection).append("validator", rule));
    }

    private static String[] tickers(String prefix, int count) {
        return IntStream.range(0, count).mapToObj(i -> prefix + i).toArray(String[]::new);
    }

    private static List<SeededPrice> seedPrices(String... tickers) {
        return List.of(tickers).stream()
                .map(ticker -> new SeededPrice(ticker, new BigDecimal("2.00"), "USD", NOW)).toList();
    }

    /** As the seed service does: an old observation and a new one per ticker. */
    private static List<PriceUpdatedEvent> seedEvents(String... tickers) {
        List<PriceUpdatedEvent> events = new ArrayList<>();
        for (String ticker : tickers) {
            events.add(new PriceUpdatedEvent(
                    ticker, new BigDecimal("1.00"), "USD", NOW.minus(25, ChronoUnit.HOURS), null, null));
            events.add(new PriceUpdatedEvent(ticker, new BigDecimal("2.00"), "USD", NOW, null, null));
        }
        return events;
    }

    private static void assertEachPublishedOnceAndInOrder(String... tickers) {
        Map<String, List<PriceUpdatedEvent>> published = published();
        for (String ticker : tickers) {
            assertThat(published.get(ticker)).as(ticker).extracting(PriceUpdatedEvent::observedAt)
                    .containsExactly(NOW.minus(25, ChronoUnit.HOURS), NOW);
        }
    }

    /** Reads the whole topic, by ticker. */
    private static Map<String, List<PriceUpdatedEvent>> published() {
        var values = new JacksonJsonDeserializer<>(PriceUpdatedEvent.class);
        values.addTrustedPackages("com.wealth.market.events");
        try (var consumer = new KafkaConsumer<>(
                Map.<String, Object>of(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers()),
                new StringDeserializer(), values)) {
            List<TopicPartition> partitions = consumer.partitionsFor("market-prices").stream()
                    .map(partition -> new TopicPartition(partition.topic(), partition.partition())).toList();
            consumer.assign(partitions);
            consumer.seekToBeginning(partitions);
            Map<TopicPartition, Long> end = consumer.endOffsets(partitions);
            Map<String, List<PriceUpdatedEvent>> events = new HashMap<>();
            while (partitions.stream().anyMatch(partition -> consumer.position(partition) < end.get(partition))) {
                for (ConsumerRecord<String, PriceUpdatedEvent> message : consumer.poll(Duration.ofMillis(200))) {
                    events.computeIfAbsent(message.key(), ticker -> new ArrayList<>()).add(message.value());
                }
            }
            return events;
        }
    }
}
