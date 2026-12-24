package com.wealth.portfolio;


import static org.assertj.core.api.Assertions.assertThat;

import com.wealth.market.events.PriceUpdatedEvent;
import com.wealth.portfolio.trace.KafkaTracePropagationProbe;
import io.micrometer.observation.ObservationRegistry;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import io.opentelemetry.api.trace.propagation.W3CTraceContextPropagator;
import io.opentelemetry.context.propagation.TextMapPropagator;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.Header;
import org.apache.kafka.common.serialization.ByteArrayDeserializer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.kafka.autoconfigure.KafkaProperties;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.support.serializer.JacksonJsonSerializer;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.ConfluentKafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Cross-service Kafka wire contract integration test (Task 6.7).
 *
 * <p>Publishes via a {@link KafkaTemplate} backed by a {@link DefaultKafkaProducerFactory} configured
 * like market-data's {@code application.yml} producer ({@code JacksonJsonSerializer} +
 * {@code spring.json.add.type.headers=true}). That reproduces the on-wire JSON body (Task 6.5) and
 * the {@code __TypeId__} header market-data emits, without a cross-module test dependency.
 *
 * <p>Consumes through portfolio-service's production listener/deserializer stack
 * ({@code PortfolioKafkaConfig} + {@code PriceUpdatedEventListener}). Asserts:
 * <ul>
 *   <li>{@code market_prices} receives {@code current_price} and {@code quote_currency}</li>
 *   <li>{@code market_price_history} receives {@code observed_at} (millisecond-truncated) and
 *       {@code price} — the enriched temporal field portfolio actually persists</li>
 *   <li>{@code previousReferencePrice}/{@code previousReferenceAt} are intentionally not asserted;
 *       portfolio does not persist them</li>
 *   <li>Listener-level {@link com.wealth.portfolio.adapter.in.messaging.MalformedEventException} routes to
 *       {@code market-prices.DLT} (distinct from unit-level deserializer rejection in 6.2)</li>
 * </ul>
 */
@Tag("integration")
@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@ActiveProfiles("local")
@Import({
    KafkaTracePropagationProbe.class,
    PriceUpdatedEventKafkaRoundTripIT.W3cPropagationConfig.class
})
// This suite tests Kafka transport/tracing mechanics with synthetic, non-catalog tickers (e.g.
// "RT_<random>", "TRC_<random>") — catalog membership isn't the concern here (see
// SupportedAssetValidatorTest / MarketPriceProjectionCurrencyTest for that). Explicitly hold the
// pre-cutover-checkpoint-9.8 permissive default so these synthetic tickers keep passing through
// regardless of the packaged artifact default (.kiro/specs/supported-asset-integrity/tasks.md Task 9).
@TestPropertySource(
        properties = {
            "management.tracing.export.enabled=false",
            "management.otlp.metrics.export.enabled=false",
            "management.tracing.sampling.probability=1.0",
            "management.tracing.propagation.type=w3c",
            "spring.kafka.template.observation-enabled=true",
            "spring.kafka.listener.observation-enabled=true",
            "app.catalog.reject-unsupported-events=false",
            "app.catalog.enforce-holding-invariant=false"
        })
class PriceUpdatedEventKafkaRoundTripIT {

    private static final String TOPIC = "market-prices";
    private static final String DLT_TOPIC = "market-prices.DLT";
    private static final Duration AWAIT_TIMEOUT = Duration.ofSeconds(30);
    private static final String TYPE_ID_HEADER = "__TypeId__";
    private static final Pattern TRACEPARENT =
            Pattern.compile("^00-([0-9a-f]{32})-([0-9a-f]{16})-([0-9a-f]{2})$");
    private static final Pattern HEX_32 = Pattern.compile("[0-9a-f]{32}");

    private static final Instant OBSERVED_AT = Instant.parse("2026-06-08T10:15:30Z");
    private static final Instant PREVIOUS_REFERENCE_AT = Instant.parse("2026-06-07T10:15:30Z");

    @Container
    static final ConfluentKafkaContainer kafka =
            new ConfluentKafkaContainer(TestContainerImages.KAFKA);

    @Container
    static final PostgreSQLContainer postgres =
            new PostgreSQLContainer(TestContainerImages.POSTGRES)
                    .withDatabaseName("portfolio_db")
                    .withUsername("wealth_user")
                    .withPassword("wealth_pass");

    @DynamicPropertySource
    static void overrideProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.kafka.bootstrap-servers", kafka::getBootstrapServers);
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
    }

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired Tracer tracer;

    @Autowired ObservationRegistry observationRegistry;

    @Autowired KafkaProperties kafkaProperties;

    private KafkaTemplate<String, PriceUpdatedEvent> marketDataLikeProducer;
    private KafkaTemplate<String, PriceUpdatedEvent> nonObservedProducer;
    private KafkaConsumer<String, byte[]> wireSniffer;
    private KafkaConsumer<String, byte[]> dltConsumer;

    @BeforeEach
    void setUp() {
        KafkaTracePropagationProbe.reset();

        Map<String, Object> producerProps = new HashMap<>(kafkaProperties.buildProducerProperties());
        producerProps.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers());
        producerProps.put(JacksonJsonSerializer.ADD_TYPE_INFO_HEADERS, true);

        ProducerFactory<String, PriceUpdatedEvent> producerFactory =
                new DefaultKafkaProducerFactory<>(
                        producerProps,
                        new StringSerializer(),
                        new JacksonJsonSerializer<>());

        marketDataLikeProducer = new KafkaTemplate<>(producerFactory);
        marketDataLikeProducer.setObservationEnabled(true);
        marketDataLikeProducer.setObservationRegistry(observationRegistry);

        Map<String, Object> nonObservedProps = new HashMap<>(producerProps);
        nonObservedProps.remove(ProducerConfig.INTERCEPTOR_CLASSES_CONFIG);
        ProducerFactory<String, PriceUpdatedEvent> nonObservedFactory =
                new DefaultKafkaProducerFactory<>(
                        nonObservedProps,
                        new StringSerializer(),
                        new JacksonJsonSerializer<>());
        nonObservedProducer = new KafkaTemplate<>(nonObservedFactory);
        nonObservedProducer.setObservationEnabled(false);

        wireSniffer =
                new KafkaConsumer<>(
                        Map.of(
                                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers(),
                                ConsumerConfig.GROUP_ID_CONFIG, "wire-sniffer-" + UUID.randomUUID(),
                                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, ByteArrayDeserializer.class));
        wireSniffer.subscribe(List.of(TOPIC));

        dltConsumer =
                new KafkaConsumer<>(
                        Map.of(
                                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers(),
                                ConsumerConfig.GROUP_ID_CONFIG, "round-trip-dlt-" + UUID.randomUUID(),
                                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, ByteArrayDeserializer.class));
        dltConsumer.subscribe(List.of(DLT_TOPIC));
    }

    @AfterEach
    void tearDown() {
        if (marketDataLikeProducer != null) {
            marketDataLikeProducer.destroy();
        }
        if (nonObservedProducer != null) {
            nonObservedProducer.destroy();
        }
        wireSniffer.close();
        dltConsumer.close();
    }

    @Test
    void marketDataLikeProducer_enrichedEvent_roundTripsToProjection() throws Exception {
        String ticker = "RT_" + UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        PriceUpdatedEvent event =
                new PriceUpdatedEvent(
                        ticker,
                        new BigDecimal("64000.50"),
                        "USD",
                        OBSERVED_AT,
                        new BigDecimal("63250.00"),
                        PREVIOUS_REFERENCE_AT);

        publishViaMarketDataLikeProducer(ticker, event);

        Instant observedAtMs = OBSERVED_AT.truncatedTo(ChronoUnit.MILLIS);

        Awaitility.await()
                .atMost(AWAIT_TIMEOUT)
                .untilAsserted(
                        () -> {
                            BigDecimal price =
                                    jdbcTemplate.queryForObject(
                                            "SELECT current_price FROM market_prices WHERE ticker = ?",
                                            BigDecimal.class,
                                            ticker);
                            String currency =
                                    jdbcTemplate.queryForObject(
                                            "SELECT quote_currency FROM market_prices WHERE ticker = ?",
                                            String.class,
                                            ticker);
                            assertThat(price).isEqualByComparingTo("64000.50");
                            assertThat(currency).isEqualTo("USD");

                            Integer historyCount =
                                    jdbcTemplate.queryForObject(
                                            """
                                            SELECT COUNT(*)
                                            FROM market_price_history
                                            WHERE ticker = ?
                                              AND observed_at = ?
                                            """,
                                            Integer.class,
                                            ticker,
                                            java.time.LocalDateTime.ofInstant(observedAtMs, java.time.ZoneOffset.UTC));
                            assertThat(historyCount).isEqualTo(1);

                            BigDecimal historyPrice =
                                    jdbcTemplate.queryForObject(
                                            """
                                            SELECT price
                                            FROM market_price_history
                                            WHERE ticker = ?
                                              AND observed_at = ?
                                            """,
                                            BigDecimal.class,
                                            ticker,
                                            java.time.LocalDateTime.ofInstant(observedAtMs, java.time.ZoneOffset.UTC));
                            assertThat(historyPrice).isEqualByComparingTo("64000.50");
                        });
    }

    @Test
    void malformedEvent_routesToDlt_projectionNotUpdated() throws Exception {
        String ticker = "BAD_" + UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        PriceUpdatedEvent event = new PriceUpdatedEvent(ticker, BigDecimal.ZERO);

        publishViaMarketDataLikeProducer(ticker, event);

        Awaitility.await()
                .atMost(AWAIT_TIMEOUT)
                .until(() -> pollDlt().stream().anyMatch(r -> ticker.equals(r.key())));

        Integer count =
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM market_prices WHERE ticker = ?", Integer.class, ticker);
        assertThat(count).isZero();
    }

    /**
     * Property 10b (listener observation): when a W3C {@code traceparent} control header is present
     * on the record, listener observation exposes an active span at consume time.
     *
     * <p>The {@code traceparent} header is hand-stamped as a test fixture (not production
     * {@code KafkaTemplate} injection). Trace-ID continuity of the injected header is
     * {@link #injectedTraceparent_consumerContinuesSameTraceIdWithDistinctSpanId()}.
     */
    @Test
    void listenerObservation_activeSpanWhenTraceparentControlHeaderPresent() throws Exception {
        String ticker = "TRC_" + UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        PriceUpdatedEvent event = new PriceUpdatedEvent(ticker, new BigDecimal("101.01"), "USD", null, null, null);

        Span producerSpan = tracer.nextSpan().name("kafka-propagation-test").start();
        try (Tracer.SpanInScope scope = tracer.withSpan(producerSpan)) {
            ProducerRecord<String, PriceUpdatedEvent> record =
                    new ProducerRecord<>(TOPIC, ticker, event);
            record.headers()
                    .add(
                            "traceparent",
                            w3cTraceparent(producerSpan).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            marketDataLikeProducer.send(record).get();

            Awaitility.await()
                    .atMost(AWAIT_TIMEOUT)
                    .untilAsserted(
                            () -> {
                                Integer count =
                                        jdbcTemplate.queryForObject(
                                                "SELECT COUNT(*) FROM market_prices WHERE ticker = ?",
                                                Integer.class,
                                                ticker);
                                assertThat(count).isEqualTo(1);
                                assertThat(KafkaTracePropagationProbe.CONSUMER_TRACE_ID.get())
                                        .isNotNull();
                            });
        } finally {
            producerSpan.end();
        }
    }

    /**
     * Property 2 (consumer half): observation-injected {@code traceparent} continues the same
     * trace ID under a distinct consumer span. Does not hand-stamp the header.
     */
    @Test
    void injectedTraceparent_consumerContinuesSameTraceIdWithDistinctSpanId() throws Exception {
        String ticker = "TRC_" + UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        PriceUpdatedEvent event = new PriceUpdatedEvent(ticker, new BigDecimal("101.01"), "USD", null, null, null);

        marketDataLikeProducer.send(TOPIC, ticker, event).get();

        List<ConsumerRecord<String, byte[]>> seen = new ArrayList<>();
        Awaitility.await()
                .atMost(AWAIT_TIMEOUT)
                .untilAsserted(
                        () -> {
                            seen.addAll(pollWire(TOPIC));
                            ConsumerRecord<String, byte[]> record =
                                    seen.stream()
                                            .filter(r -> ticker.equals(r.key()))
                                            .findFirst()
                                            .orElse(null);
                            assertThat(record).isNotNull();
                            Header header = record.headers().lastHeader("traceparent");
                            assertThat(header)
                                    .as("W3C traceparent must be injected by observation, not the test")
                                    .isNotNull();
                            String traceparent = new String(header.value(), StandardCharsets.UTF_8);
                            Matcher matcher = TRACEPARENT.matcher(traceparent);
                            assertThat(matcher.matches())
                                    .as("on-wire traceparent must be a valid W3C header: %s", traceparent)
                                    .isTrue();
                            String producerTraceId = matcher.group(1);
                            String producerSpanId = matcher.group(2);

                            assertThat(KafkaTracePropagationProbe.CONSUMER_TRACE_ID.get())
                                    .as("consumer must continue the producer trace")
                                    .isEqualTo(producerTraceId);
                            assertThat(KafkaTracePropagationProbe.CONSUMER_SPAN_ID.get())
                                    .as("consumer span must be distinct from producer-send span")
                                    .isNotNull()
                                    .isNotEqualTo(producerSpanId);
                        });
    }

    /**
     * Property 3: a missing {@code traceparent} starts a new valid W3C trace and the
     * well-formed event is still processed (not failed / DLT).
     */
    @Test
    void absentTraceparent_startsNewValidTraceAndProcessesMessage() throws Exception {
        String ticker = "TRC_" + UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        PriceUpdatedEvent event = new PriceUpdatedEvent(ticker, new BigDecimal("101.01"), "USD", null, null, null);
        sendWithoutObservation(new ProducerRecord<>(TOPIC, ticker, event));

        List<ConsumerRecord<String, byte[]>> seen = new ArrayList<>();
        Awaitility.await()
                .atMost(AWAIT_TIMEOUT)
                .untilAsserted(
                        () -> {
                            seen.addAll(pollWire(TOPIC));
                            ConsumerRecord<String, byte[]> record =
                                    seen.stream()
                                            .filter(r -> ticker.equals(r.key()))
                                            .findFirst()
                                            .orElse(null);
                            assertThat(record).isNotNull();
                            assertThat(record.headers().lastHeader("traceparent"))
                                    .as("absent-traceparent send must not inject a valid header")
                                    .isNull();

                            Integer count =
                                    jdbcTemplate.queryForObject(
                                            "SELECT COUNT(*) FROM market_prices WHERE ticker = ?",
                                            Integer.class,
                                            ticker);
                            assertThat(count).as("message must still be processed").isEqualTo(1);

                            assertThat(KafkaTracePropagationProbe.CONSUMER_TRACE_ID.get())
                                    .as("consumer must start a new valid W3C trace")
                                    .matches("[0-9a-f]{32}");
                            assertThat(KafkaTracePropagationProbe.CONSUMER_SPAN_ID.get())
                                    .as("consumer span id must be valid W3C")
                                    .matches("[0-9a-f]{16}");
                        });

        assertThat(pollDlt().stream().map(ConsumerRecord::key))
                .as("well-formed event must not land on DLT")
                .doesNotContain(ticker);
    }

    /**
     * Property 3: a malformed {@code traceparent} starts a new valid W3C trace and the
     * well-formed event is still processed (not failed / DLT).
     */
    @Test
    void malformedTraceparent_startsNewValidTraceAndProcessesMessage() throws Exception {
        String ticker = "TRC_" + UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        String garbage = "not-a-traceparent";
        PriceUpdatedEvent event = new PriceUpdatedEvent(ticker, new BigDecimal("101.01"), "USD", null, null, null);
        ProducerRecord<String, PriceUpdatedEvent> outbound =
                new ProducerRecord<>(TOPIC, ticker, event);
        outbound.headers().add("traceparent", garbage.getBytes(StandardCharsets.UTF_8));
        sendWithoutObservation(outbound);

        List<ConsumerRecord<String, byte[]>> seen = new ArrayList<>();
        Awaitility.await()
                .atMost(AWAIT_TIMEOUT)
                .untilAsserted(
                        () -> {
                            seen.addAll(pollWire(TOPIC));
                            ConsumerRecord<String, byte[]> record =
                                    seen.stream()
                                            .filter(r -> ticker.equals(r.key()))
                                            .findFirst()
                                            .orElse(null);
                            assertThat(record).isNotNull();
                            Header header = record.headers().lastHeader("traceparent");
                            assertThat(header).isNotNull();
                            assertThat(new String(header.value(), StandardCharsets.UTF_8))
                                    .as("malformed header must not be overwritten by observation")
                                    .isEqualTo(garbage);

                            Integer count =
                                    jdbcTemplate.queryForObject(
                                            "SELECT COUNT(*) FROM market_prices WHERE ticker = ?",
                                            Integer.class,
                                            ticker);
                            assertThat(count).as("message must still be processed").isEqualTo(1);

                            String consumerTraceId = KafkaTracePropagationProbe.CONSUMER_TRACE_ID.get();
                            assertThat(consumerTraceId)
                                    .as("consumer must start a new valid W3C trace")
                                    .matches("[0-9a-f]{32}");
                            assertThat(KafkaTracePropagationProbe.CONSUMER_SPAN_ID.get())
                                    .as("consumer span id must be valid W3C")
                                    .matches("[0-9a-f]{16}");
                            Matcher fragment = HEX_32.matcher(garbage);
                            while (fragment.find()) {
                                assertThat(consumerTraceId)
                                        .as("new trace must not reuse a 32-hex fragment of the garbage header")
                                        .isNotEqualTo(fragment.group());
                            }
                        });

        assertThat(pollDlt().stream().map(ConsumerRecord::key))
                .as("well-formed event must not land on DLT")
                .doesNotContain(ticker);
    }

    /**
     * Send on a path that does not run Kafka observation, so a missing/malformed
     * {@code traceparent} is not replaced by a valid injected header.
     */
    private void sendWithoutObservation(ProducerRecord<String, PriceUpdatedEvent> record)
            throws Exception {
        nonObservedProducer.send(record).get();
    }

    private void publishViaMarketDataLikeProducer(String key, PriceUpdatedEvent event) throws Exception {
        marketDataLikeProducer.send(TOPIC, key, event).get();

        Awaitility.await()
                .atMost(AWAIT_TIMEOUT)
                .untilAsserted(
                        () -> {
                            ConsumerRecord<String, byte[]> record =
                                    pollWire(TOPIC).stream()
                                            .filter(r -> key.equals(r.key()))
                                            .findFirst()
                                            .orElseThrow(
                                                    () ->
                                                            new AssertionError(
                                                                    "No Kafka record found for key " + key));
                            Header typeHeader = record.headers().lastHeader(TYPE_ID_HEADER);
                            assertThat(typeHeader).isNotNull();
                            assertThat(new String(typeHeader.value())).contains("PriceUpdatedEvent");
                        });
    }

    private List<ConsumerRecord<String, byte[]>> pollWire(String topic) {
        var records = wireSniffer.poll(Duration.ofMillis(500));
        List<ConsumerRecord<String, byte[]>> result = new ArrayList<>();
        records.records(topic).forEach(result::add);
        return result;
    }

    private List<ConsumerRecord<String, byte[]>> pollDlt() {
        var records = dltConsumer.poll(Duration.ofMillis(500));
        List<ConsumerRecord<String, byte[]>> result = new ArrayList<>();
        records.forEach(result::add);
        return result;
    }

    private static String w3cTraceparent(Span span) {
        return "00-%s-%s-%02x"
                .formatted(
                        span.context().traceId(),
                        span.context().spanId(),
                        Boolean.TRUE.equals(span.context().sampled()) ? 0x01 : 0x00);
    }

    /**
     * Boot 4 gates the W3C {@link TextMapPropagator} on tracing export. Keep OTLP export off
     * (task 7.3) and still allow observation to inject {@code traceparent}.
     */
    @TestConfiguration(proxyBeanMethods = false)
    static class W3cPropagationConfig {

        @Bean
        TextMapPropagator w3cTextMapPropagator() {
            return W3CTraceContextPropagator.getInstance();
        }
    }
}
