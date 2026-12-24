package com.wealth.market.adapter.out.persistence;

import java.time.Instant;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import com.wealth.market.events.PriceUpdatedEvent;

/** Only a sent event has a {@code sentAt}, so the expiry index never deletes a waiting or parked one. */
@Document(collection = "outbox_events")
record OutboxEventDocument(
        @Id String id,
        String type,
        String key,
        PriceUpdatedEvent event,
        Status status,
        String error,
        Instant createdAt,
        Instant sentAt) {

    enum Status { PENDING, SENT, PARKED }

    static OutboxEventDocument waiting(PriceUpdatedEvent event, Instant createdAt) {
        return new OutboxEventDocument(
                null, "PriceUpdated", event.ticker(), event, Status.PENDING, null, createdAt, null);
    }
}
