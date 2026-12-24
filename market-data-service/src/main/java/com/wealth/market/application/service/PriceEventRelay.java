package com.wealth.market.application.service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.wealth.market.application.port.in.RelayPriceEvents;
import com.wealth.market.application.port.out.EventRejectedException;
import com.wealth.market.application.port.out.PriceEventOutbox;
import com.wealth.market.application.port.out.PriceEventOutbox.PendingEvent;
import com.wealth.market.application.port.out.PriceEventPublisher;
import com.wealth.market.application.port.out.RelayLease;

/**
 * Sends the waiting price events to Kafka and marks them as sent once Kafka has confirmed them.
 *
 * <p>A crash between the two steps sends an event twice, never zero times, so the consumers must accept
 * repeats. Events of one ticker keep their order: only one relay works at a time, and it sends one event
 * of each ticker per wave (ADR-007).
 */
@Service
public class PriceEventRelay implements RelayPriceEvents {

    private static final Logger log = LoggerFactory.getLogger(PriceEventRelay.class);

    /**
     * Longer than a wave takes when Kafka is down. The first send then gives up after 40 seconds: 30 for the
     * cluster id that Spring's tracing asks for, and 10 for the topic. Delivery may take another 30
     * (application.yml). A wave that takes longer lets a second relay start; events are then repeated, not lost.
     */
    private static final Duration LEASE_LENGTH = Duration.ofSeconds(120);
    /** Longer than the lease, so waiting for a crashed relay always ends with the lease in hand. */
    private static final Duration LONGEST_WAIT = LEASE_LENGTH.plusSeconds(5);
    private static final long RETRY_MILLIS = 200;

    private final PriceEventOutbox outbox;
    private final RelayLease lease;
    private final PriceEventPublisher publisher;

    public PriceEventRelay(PriceEventOutbox outbox, RelayLease lease, PriceEventPublisher publisher) {
        this.outbox = outbox;
        this.lease = lease;
        this.publisher = publisher;
    }

    @Override
    public RelayResult relay() {
        if (outbox.waiting() == 0) {
            return new RelayResult(0, 0, 0);
        }
        int sent = 0;
        int parked = 0;
        String owner = UUID.randomUUID().toString();
        if (waitForLease(owner)) {
            try {
                Wave wave;
                do {
                    wave = sendNextWave();
                    sent += wave.sent();
                    parked += wave.parked();
                } while (!wave.last() && lease.acquire(owner, LEASE_LENGTH));
            } finally {
                lease.release(owner);
            }
        }
        RelayResult result = new RelayResult(sent, parked, outbox.waiting());
        log.info("Price event relay: sent={} parked={} waiting={}", sent, parked, result.waiting());
        return result;
    }

    private record Wave(int sent, int parked, boolean last) {}

    private Wave sendNextWave() {
        List<PendingEvent> wave = outbox.nextWave();
        Map<PendingEvent, CompletableFuture<?>> sends = new LinkedHashMap<>();
        for (PendingEvent pending : wave) {
            CompletableFuture<?> send = publisher.publish(pending.event());
            sends.put(pending, send);
            // Without Kafka every further send would block as long as this one did.
            if (send.isDone() && isOutage(failureOf(send))) {
                break;
            }
        }

        List<String> sent = new ArrayList<>();
        int parked = 0;
        boolean outage = false;
        for (Map.Entry<PendingEvent, CompletableFuture<?>> entry : sends.entrySet()) {
            PendingEvent pending = entry.getKey();
            Throwable failure = failureOf(entry.getValue());
            if (failure == null) {
                sent.add(pending.id());
            } else if (isOutage(failure)) {
                outage = true;
                log.warn("Kafka did not take the price event for {}; it stays waiting. cause={}",
                        pending.event().ticker(), failure.toString());
            } else {
                outbox.park(pending.id(), failure.getMessage());
                parked++;
                log.error("Kafka will never take the price event {} for {}; parked it",
                        pending.id(), pending.event().ticker(), failure);
            }
        }
        outbox.markSent(sent);
        return new Wave(sent.size(), parked, wave.isEmpty() || outage);
    }

    private static boolean isOutage(Throwable failure) {
        return failure != null && !(failure instanceof EventRejectedException);
    }

    /** Waits for the answer: null when Kafka confirmed the event. */
    private static Throwable failureOf(CompletableFuture<?> send) {
        try {
            send.join();
            return null;
        } catch (CompletionException e) {
            return e.getCause() == null ? e : e.getCause();
        }
    }

    private boolean waitForLease(String owner) {
        long deadline = System.nanoTime() + LONGEST_WAIT.toNanos();
        while (!lease.acquire(owner, LEASE_LENGTH)) {
            if (System.nanoTime() > deadline) {
                log.warn("Price event relay: another relay is still working; the events stay waiting");
                return false;
            }
            try {
                Thread.sleep(RETRY_MILLIS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return true;
    }
}
