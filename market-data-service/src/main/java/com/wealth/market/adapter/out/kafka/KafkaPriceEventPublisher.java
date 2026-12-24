package com.wealth.market.adapter.out.kafka;

import com.wealth.market.application.port.out.PriceEventPublisher;
import com.wealth.market.events.PriceUpdatedEvent;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

import java.util.concurrent.CompletableFuture;

@Component
public class KafkaPriceEventPublisher implements PriceEventPublisher {

    private static final String TOPIC = "market-prices";

    private final KafkaTemplate<String, PriceUpdatedEvent> kafkaTemplate;

    public KafkaPriceEventPublisher(KafkaTemplate<String, PriceUpdatedEvent> kafkaTemplate) {
        this.kafkaTemplate = kafkaTemplate;
    }

    @Override
    public CompletableFuture<?> publish(PriceUpdatedEvent event) {
        return kafkaTemplate.send(TOPIC, event.ticker(), event);
    }

    @Override
    public void flush() {
        kafkaTemplate.flush();
    }
}
