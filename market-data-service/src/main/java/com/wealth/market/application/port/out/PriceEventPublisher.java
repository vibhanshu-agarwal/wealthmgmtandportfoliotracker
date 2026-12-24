package com.wealth.market.application.port.out;

import java.util.concurrent.CompletableFuture;

import com.wealth.market.events.PriceUpdatedEvent;

/** Tells the other services about a new price. */
public interface PriceEventPublisher {

    /**
     * Never throws. The future completes when Kafka has confirmed the event. It fails with an
     * {@link EventRejectedException} if sending again is pointless, and with any other exception if Kafka
     * could not be reached.
     */
    CompletableFuture<?> publish(PriceUpdatedEvent event);
}
