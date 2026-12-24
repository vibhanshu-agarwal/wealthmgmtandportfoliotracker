package com.wealth.insight.adapter.in.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.ByteArrayDeserializer;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Bean;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.ConfluentKafkaContainer;
import tools.jackson.databind.json.JsonMapper;

import com.wealth.insight.TestContainerImages;
import com.wealth.market.events.PriceUpdatedEvent;

/** What happens to a price event that insight-service cannot process. */
@Tag("integration")
@Testcontainers
@ExtendWith(OutputCaptureExtension.class)
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = {"spring.ai.model.chat=none", "spring.data.redis.timeout=500ms"})
class PriceEventDeadLetterIT {

    private static final String TOPIC = "market-prices";
    private static final String DEAD_LETTER_TOPIC = "market-prices.insight.DLT";
    private static final Duration LIMIT = Duration.ofSeconds(60);
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** Creates no topic by itself, so the service has to declare the dead-letter topic. */
    @Container
    static final ConfluentKafkaContainer kafka = new ConfluentKafkaContainer(TestContainerImages.KAFKA)
            .withEnv("KAFKA_AUTO_CREATE_TOPICS_ENABLE", "false");

    /** Redis stays down as long as the file exists. The container, and with it the port, stays. */
    @Container
    static final GenericContainer<?> redis = new GenericContainer<>(TestContainerImages.REDIS)
            .withExposedPorts(6379)
            .withCommand("sh", "-c", "while true; do [ -e /tmp/down ] || redis-server; sleep 0.2; done");

    @DynamicPropertySource
    static void containers(DynamicPropertyRegistry registry) {
        registry.add("spring.kafka.bootstrap-servers", kafka::getBootstrapServers);
        registry.add("spring.data.redis.url", () -> "redis://" + redis.getHost() + ":" + redis.getMappedPort(6379));
    }

    @TestConfiguration
    static class SourceTopic {
        /** In production market-data-service owns it. Two partitions: more than the dead-letter topic has. */
        @Bean
        NewTopic marketPrices() {
            return TopicBuilder.name(TOPIC).partitions(2).build();
        }
    }

    @Autowired
    private StringRedisTemplate redisTemplate;

    private final String ticker = "T" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    private final List<ConsumerRecord<String, byte[]>> deadLetters = new ArrayList<>();
    private KafkaProducer<String, byte[]> producer;
    private KafkaConsumer<String, byte[]> deadLetterReader;

    @BeforeEach
    void connect() {
        producer = new KafkaProducer<>(
                Map.of(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers()),
                new StringSerializer(), new ByteArraySerializer());
        deadLetterReader = new KafkaConsumer<>(
                Map.of(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers(),
                        ConsumerConfig.GROUP_ID_CONFIG, "test-" + ticker,
                        ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest"),
                new StringDeserializer(), new ByteArrayDeserializer());
        deadLetterReader.subscribe(List.of(DEAD_LETTER_TOPIC));
    }

    @AfterEach
    void disconnect() {
        producer.close();
        deadLetterReader.close();
    }

    @Test
    void anUnreadableRecordLandsInTheDeadLetterTopicUnchanged(CapturedOutput output) throws Exception {
        byte[] unreadable = "not json, ünreadable".getBytes(StandardCharsets.UTF_8);

        // Partition 1 does not exist in the dead-letter topic.
        producer.send(new ProducerRecord<>(TOPIC, 1, ticker, unreadable)).get();

        assertThat(awaitDeadLetter().value()).isEqualTo(unreadable);
        await().atMost(LIMIT).untilAsserted(() -> assertThat(output.toString().lines())
                .anyMatch(line -> line.contains("ERROR") && line.contains("[INSIGHT-DLQ]")
                        && line.contains("market-prices-1@") && line.contains(DEAD_LETTER_TOPIC)));
    }

    @Test
    void aRecordAfterABadOneIsProcessed() throws Exception {
        send(null, "{\"ticker\":");
        send(null, JSON.writeValueAsString(new PriceUpdatedEvent(" ", new BigDecimal("100.00"))));
        send(null, JSON.writeValueAsString(new PriceUpdatedEvent(ticker, new BigDecimal("0"))));
        send(null, JSON.writeValueAsString(new PriceUpdatedEvent(ticker, new BigDecimal("250.00"))));

        await().atMost(LIMIT).untilAsserted(() -> assertThat(latestPrice()).isEqualTo("250.00"));
        await().atMost(LIMIT).untilAsserted(() -> assertThat(deadLettersOfThisTest())
                .extracting(record -> new String(record.value(), StandardCharsets.UTF_8))
                .contains("{\"ticker\":")
                .anyMatch(json -> json.contains("\" \""))
                .anyMatch(json -> json.contains("\"newPrice\":0"))
                .noneMatch(json -> json.contains("250.00")));
    }

    @Test
    void anEventOfAnUntrustedTypeIsRejected() throws Exception {
        send("java.io.File", JSON.writeValueAsString(new PriceUpdatedEvent(ticker, new BigDecimal("250.00"))));

        var stackTrace = awaitDeadLetter().headers().lastHeader(KafkaHeaders.DLT_EXCEPTION_STACKTRACE);
        assertThat(new String(stackTrace.value(), StandardCharsets.UTF_8))
                .contains("'java.io.File' is not in the trusted packages");
        assertThat(latestPrice()).isNull();
    }

    /** Spring Kafka always trusts java.lang, so this record is readable, but it is no price event. */
    @Test
    void aRecordOfAnotherJavaTypeDoesNotBlockTheTopic() throws Exception {
        send("java.lang.String", "\"no event\"");
        send(null, JSON.writeValueAsString(new PriceUpdatedEvent(ticker, new BigDecimal("250.00"))));

        await().atMost(LIMIT).untilAsserted(() -> assertThat(latestPrice()).isEqualTo("250.00"));
        assertThat(awaitDeadLetter().value()).asString().isEqualTo("\"no event\"");
    }

    @Test
    void anEventWaitsUntilRedisIsBack() throws Exception {
        redis.execInContainer("sh", "-c", "touch /tmp/down; redis-cli shutdown nosave");
        try {
            send(null, JSON.writeValueAsString(new PriceUpdatedEvent(ticker, new BigDecimal("250.00"))));
            // Longer than the three retries that any other error gets: 1 + 2 + 4 seconds.
            Thread.sleep(Duration.ofSeconds(14));
        } finally {
            redis.execInContainer("rm", "/tmp/down");
        }

        // The connection of the test needs a moment as well.
        await().atMost(LIMIT).ignoreExceptionsInstanceOf(DataAccessException.class)
                .untilAsserted(() -> assertThat(latestPrice()).isEqualTo("250.00"));
        assertThat(deadLettersOfThisTest()).isEmpty();
    }

    private void send(String type, String json) throws Exception {
        var event = new ProducerRecord<>(TOPIC, 0, ticker, json.getBytes(StandardCharsets.UTF_8));
        if (type != null) {
            event.headers().add("__TypeId__", type.getBytes(StandardCharsets.UTF_8));
        }
        producer.send(event).get();
    }

    private String latestPrice() {
        return redisTemplate.opsForValue().get("market:latest:" + ticker);
    }

    private ConsumerRecord<String, byte[]> awaitDeadLetter() {
        await().atMost(LIMIT).until(() -> !deadLettersOfThisTest().isEmpty());
        return deadLetters.getFirst();
    }

    /** The trace probe of the tests reads the topic too, so a record can arrive twice. */
    private List<ConsumerRecord<String, byte[]>> deadLettersOfThisTest() {
        deadLetterReader.poll(Duration.ofMillis(500))
                .forEach(record -> {
                    if (ticker.equals(record.key())) {
                        deadLetters.add(record);
                    }
                });
        return deadLetters;
    }
}
