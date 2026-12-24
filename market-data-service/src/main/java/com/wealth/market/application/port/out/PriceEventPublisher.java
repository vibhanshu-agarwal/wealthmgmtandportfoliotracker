package com.wealth.market.application.port.out;

import com.wealth.market.events.PriceUpdatedEvent;

import java.util.concurrent.CompletableFuture;

/** Tells the other services about a new price. */
public interface PriceEventPublisher {

    /** Throws at once if the client rejects the send. The future fails if the broker rejects it later. */
    CompletableFuture<?> publish(PriceUpdatedEvent event);

    void flush();
}
