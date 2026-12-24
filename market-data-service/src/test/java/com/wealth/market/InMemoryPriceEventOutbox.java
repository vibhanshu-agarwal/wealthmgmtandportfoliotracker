package com.wealth.market;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.wealth.market.application.port.out.PriceEventOutbox;
import com.wealth.market.application.port.out.RelayLease;
import com.wealth.market.events.PriceUpdatedEvent;

/** For unit tests of the services. {@code PriceOutboxIT} tests the real one. */
public class InMemoryPriceEventOutbox implements PriceEventOutbox, RelayLease {

    private final List<PriceUpdatedEvent> added = new ArrayList<>();
    private final Map<String, PendingEvent> waiting = new LinkedHashMap<>();
    private final Map<String, String> parked = new LinkedHashMap<>();

    /** Every event ever added. */
    public List<PriceUpdatedEvent> added() {
        return added;
    }

    /** Ticker and reason of every parked event. */
    public Map<String, String> parked() {
        return parked;
    }

    @Override
    public void add(List<PriceUpdatedEvent> events) {
        for (PriceUpdatedEvent event : events) {
            added.add(event);
            String id = String.valueOf(added.size());
            waiting.put(id, new PendingEvent(id, event));
        }
    }

    @Override
    public List<PendingEvent> nextWave() {
        Map<String, PendingEvent> oldestOfEachTicker = new LinkedHashMap<>();
        waiting.values().forEach(pending -> oldestOfEachTicker.putIfAbsent(pending.event().ticker(), pending));
        return List.copyOf(oldestOfEachTicker.values());
    }

    @Override
    public void markSent(Collection<String> ids) {
        ids.forEach(waiting::remove);
    }

    @Override
    public void park(String id, String reason) {
        parked.put(waiting.remove(id).event().ticker(), reason);
    }

    @Override
    public long waiting() {
        return waiting.size();
    }

    @Override
    public boolean acquire(String owner, Duration length) {
        return true;
    }

    @Override
    public void release(String owner) {}
}
