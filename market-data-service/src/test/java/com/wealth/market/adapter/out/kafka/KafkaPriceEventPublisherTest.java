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

    /** The relay marks an event as sent unless the future fails, so no error may get lost on the way. */
    @Test
    void anErrorThatIsThrownFailsTheFuture() {
        var error = new IllegalStateException("no broker");
        when(kafkaTemplate.send("market-prices", "AAPL", EVENT)).thenThrow(error);

        assertThat(publisher.publish(EVENT)).isCompletedExceptionally();
        assertThatThrownBy(() -> publisher.publish(EVENT).join()).hasCause(error);
    }

    @Test
    void anErrorThatArrivesLaterFailsTheFuture() {
        var error = new IllegalStateException("no broker");
        CompletableFuture<SendResult<String, PriceUpdatedEvent>> send = CompletableFuture.failedFuture(error);
        when(kafkaTemplate.send("market-prices", "AAPL", EVENT)).thenReturn(send);

        assertThatThrownBy(() -> publisher.publish(EVENT).join()).hasCause(error);
    }
}
