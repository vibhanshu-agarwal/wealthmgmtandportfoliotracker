package com.wealth.insight.adapter.in.messaging;

import com.wealth.insight.application.port.in.RecordPriceUpdate;
import com.wealth.market.events.PriceUpdatedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Service;


/**
 * Kafka consumer for market price updates.
 *
 * <p>Wave 3 / Task 8.1: forwards the full enriched event to {@link RecordPriceUpdate},
 * which keys observations by {@code (ticker, observedAt)} identity. An old-shape event
 * (missing {@code observedAt}) counts only while its ticker has no dated observation. It
 * never adds one to the trend window (no receive-time fabrication).
 */
@Service
public class InsightEventListener {

    private static final Logger log = LoggerFactory.getLogger(InsightEventListener.class);

    private final RecordPriceUpdate recordPriceUpdate;

    public InsightEventListener(RecordPriceUpdate recordPriceUpdate) {
        this.recordPriceUpdate = recordPriceUpdate;
    }

    @KafkaListener(topics = "market-prices", groupId = "insight-group", containerFactory = "kafkaListenerContainerFactory")
    public void onPriceUpdated(PriceUpdatedEvent event) {
        if (event == null || event.ticker() == null || event.ticker().isBlank()
                || event.newPrice() == null || event.newPrice().signum() <= 0) {
            throw new MalformedEventException("A price event needs a ticker and a positive price, got: " + event);
        }
        log.info("Insight: Processing price update for ticker: {} @ {} (observedAt={})",
                event.ticker(), event.newPrice(), event.observedAt());
        recordPriceUpdate.processUpdate(event);
    }
}
