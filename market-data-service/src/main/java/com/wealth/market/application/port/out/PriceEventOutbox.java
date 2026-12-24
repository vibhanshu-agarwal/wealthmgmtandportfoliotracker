package com.wealth.market.application.port.out;

import java.util.Collection;
import java.util.List;

import com.wealth.market.events.PriceUpdatedEvent;

/** Events that still have to reach Kafka, kept in the same database as the prices (ADR-007). */
public interface PriceEventOutbox {

    /** Must run in the transaction that saves the price, and fails outside one. */
    void add(List<PriceUpdatedEvent> events);

    /** The oldest waiting event of each ticker. Never two of one ticker, so they cannot overtake each other. */
    List<PendingEvent> nextWave();

    void markSent(Collection<String> ids);

    /** Sets an event aside that Kafka will never accept. It is kept for a person to look at. */
    void park(String id, String reason);

    /** Events that are neither sent nor parked. */
    long waiting();

    record PendingEvent(String id, PriceUpdatedEvent event) {}
}
