package com.wealth.market.adapter.out.kafka;

import java.util.concurrent.CompletableFuture;

import org.apache.kafka.common.errors.RecordTooLargeException;
import org.apache.kafka.common.errors.SerializationException;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.stereotype.Component;

import com.wealth.market.application.port.out.EventRejectedException;
import com.wealth.market.application.port.out.PriceEventPublisher;
import com.wealth.market.events.PriceUpdatedEvent;

@Component
public class KafkaPriceEventPublisher implements PriceEventPublisher {

    private static final String TOPIC = "market-prices";

    private final KafkaTemplate<String, PriceUpdatedEvent> kafkaTemplate;

    public KafkaPriceEventPublisher(KafkaTemplate<String, PriceUpdatedEvent> kafkaTemplate) {
        this.kafkaTemplate = kafkaTemplate;
    }

    @Override
    public CompletableFuture<?> publish(PriceUpdatedEvent event) {
        try {
            return kafkaTemplate.send(TOPIC, event.ticker(), event)
                    .exceptionallyCompose(KafkaPriceEventPublisher::failed);
        } catch (RuntimeException e) {
            return failed(e);
        }
    }

    /** The template wraps these errors differently, depending on whether the client or the broker found them. */
    private static CompletableFuture<SendResult<String, PriceUpdatedEvent>> failed(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof SerializationException || cause instanceof RecordTooLargeException) {
                return CompletableFuture.failedFuture(new EventRejectedException(failure));
            }
        }
        return CompletableFuture.failedFuture(failure);
    }
}
