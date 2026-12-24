package com.wealth.market.adapter.out.kafka;

import com.wealth.market.events.PriceUpdatedEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class KafkaPriceEventPublisherTest {

    private static final PriceUpdatedEvent EVENT = new PriceUpdatedEvent(
            "AAPL", new BigDecimal("195.00"), "USD", Instant.parse("2026-12-24T09:00:00Z"), null, null);

    private KafkaTemplate<String, PriceUpdatedEvent> kafkaTemplate;
    private KafkaPriceEventPublisher publisher;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        kafkaTemplate = mock(KafkaTemplate.class);
        publisher = new KafkaPriceEventPublisher(kafkaTemplate);
    }

    /** Hiding this in a failed future would let a price update succeed in silence. */
    @Test
    void immediateRejectionIsThrown() {
        var rejected = new IllegalStateException("serialization failure");
        when(kafkaTemplate.send("market-prices", "AAPL", EVENT)).thenThrow(rejected);

        assertThatThrownBy(() -> publisher.publish(EVENT)).isSameAs(rejected);
    }

    @Test
    void laterRejectionFailsTheFuture() {
        CompletableFuture<SendResult<String, PriceUpdatedEvent>> rejected =
                CompletableFuture.failedFuture(new IllegalStateException("broker rejected"));
        when(kafkaTemplate.send("market-prices", "AAPL", EVENT)).thenReturn(rejected);

        assertThat(publisher.publish(EVENT)).isCompletedExceptionally();
    }

    @Test
    void flushReachesKafka() {
        publisher.flush();

        verify(kafkaTemplate).flush();
    }
}
