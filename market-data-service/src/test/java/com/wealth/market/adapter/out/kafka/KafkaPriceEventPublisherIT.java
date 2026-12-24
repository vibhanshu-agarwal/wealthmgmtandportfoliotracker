package com.wealth.market.adapter.out.kafka;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.config.TopicConfig;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.serializer.JacksonJsonSerializer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.ConfluentKafkaContainer;

import com.wealth.market.TestContainerImages;
import com.wealth.market.application.port.out.EventRejectedException;
import com.wealth.market.events.PriceUpdatedEvent;

/** With the real client, because a mocked one would only repeat what we believe about its errors. */
@Tag("integration")
@Testcontainers
class KafkaPriceEventPublisherIT {

    private static final PriceUpdatedEvent EVENT = new PriceUpdatedEvent("AAPL", new BigDecimal("195.00"));

    @Container
    static final ConfluentKafkaContainer kafka = new ConfluentKafkaContainer(TestContainerImages.KAFKA);

    @BeforeAll
    static void topicForVerySmallMessages() throws Exception {
        try (Admin admin = Admin.create(
                Map.of(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, (Object) kafka.getBootstrapServers()))) {
            admin.createTopics(List.of(new NewTopic("market-prices", 1, (short) 1)
                    .configs(Map.of(TopicConfig.MAX_MESSAGE_BYTES_CONFIG, "50")))).all().get();
        }
    }

    @Test
    void anEventThatCannotBeSerializedIsRejected() {
        assertThat(failureWith(Map.of(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, ByteArraySerializer.class)))
                .isInstanceOf(EventRejectedException.class);
    }

    @Test
    void anEventThatIsTooLargeForTheClientIsRejected() {
        assertThat(failureWith(Map.of(ProducerConfig.MAX_REQUEST_SIZE_CONFIG, 50)))
                .isInstanceOf(EventRejectedException.class);
    }

    @Test
    void anEventThatIsTooLargeForTheBrokerIsRejected() {
        assertThat(failureWith(Map.of())).isInstanceOf(EventRejectedException.class);
    }

    @Test
    void anUnreachableBrokerIsNoRejection() {
        assertThat(failureWith(Map.of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, "localhost:1", ProducerConfig.MAX_BLOCK_MS_CONFIG, 1000)))
                .isNotNull().isNotInstanceOf(EventRejectedException.class);
    }

    private static Throwable failureWith(Map<String, Object> settings) {
        Map<String, Object> config = new HashMap<>(Map.of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers(),
                ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, JacksonJsonSerializer.class));
        config.putAll(settings);
        var factory = new DefaultKafkaProducerFactory<String, PriceUpdatedEvent>(config);
        try {
            var publisher = new KafkaPriceEventPublisher(new KafkaTemplate<>(factory));
            return catchThrowable(() -> publisher.publish(EVENT).join()).getCause();
        } finally {
            factory.destroy();
        }
    }
}
