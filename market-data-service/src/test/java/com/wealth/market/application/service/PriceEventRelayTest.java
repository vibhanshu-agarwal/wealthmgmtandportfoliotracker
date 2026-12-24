package com.wealth.market.application.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.Test;

import com.wealth.market.InMemoryPriceEventOutbox;
import com.wealth.market.application.port.in.RelayPriceEvents.RelayResult;
import com.wealth.market.application.port.out.EventRejectedException;
import com.wealth.market.events.PriceUpdatedEvent;

class PriceEventRelayTest {

    private final InMemoryPriceEventOutbox outbox = new InMemoryPriceEventOutbox();
    private final List<String> attempts = new ArrayList<>();
    private final Map<String, CompletableFuture<?>> answers = new HashMap<>();
    private final PriceEventRelay relay = new PriceEventRelay(outbox, outbox, this::publish);

    private CompletableFuture<?> publish(PriceUpdatedEvent event) {
        attempts.add(event.ticker() + " " + event.newPrice());
        return answers.getOrDefault(event.ticker(), CompletableFuture.completedFuture(null));
    }

    @Test
    void eventsOfOneTickerKeepTheirOrder() {
        outbox.add(List.of(event("AAPL", 1), event("AAPL", 2), event("MSFT", 7), event("AAPL", 3)));

        assertThat(relay.relay()).isEqualTo(new RelayResult(4, 0, 0));

        assertThat(attempts).containsSubsequence("AAPL 1", "AAPL 2", "AAPL 3").contains("MSFT 7");
    }

    @Test
    void aRowKafkaRefusesIsParkedAndTheOthersAreSent() {
        answers.put("BAD", CompletableFuture.failedFuture(new EventRejectedException(new RuntimeException("too large"))));
        outbox.add(List.of(event("AAPL", 1), event("BAD", 1), event("MSFT", 1), event("AAPL", 2)));

        assertThat(relay.relay()).isEqualTo(new RelayResult(3, 1, 0));

        assertThat(outbox.parked()).containsExactly(Map.entry("BAD", "too large"));
    }

    @Test
    void anOutageParksNothingAndStopsAtOnce() {
        answers.put("AAPL", CompletableFuture.failedFuture(new RuntimeException("no broker")));
        outbox.add(List.of(event("AAPL", 1), event("MSFT", 1), event("NVDA", 1)));

        assertThat(relay.relay()).isEqualTo(new RelayResult(0, 0, 3));

        assertThat(attempts).as("every further send would wait for Kafka again").containsExactly("AAPL 1");
        assertThat(outbox.parked()).isEmpty();
    }

    @Test
    void anOutageInTheMiddleOfAWaveKeepsWhatWasConfirmed() {
        CompletableFuture<Object> lost = new CompletableFuture<>();
        answers.put("MSFT", lost);
        CompletableFuture.delayedExecutor(50, java.util.concurrent.TimeUnit.MILLISECONDS)
                .execute(() -> lost.completeExceptionally(new RuntimeException("connection lost")));
        outbox.add(List.of(event("AAPL", 1), event("MSFT", 1), event("NVDA", 1), event("AAPL", 2)));

        assertThat(relay.relay()).isEqualTo(new RelayResult(2, 0, 2));

        assertThat(attempts).containsExactly("AAPL 1", "MSFT 1", "NVDA 1");
    }

    @Test
    void aRelayThatLosesTheLeaseStopsSending() {
        var onlyOnce = new InMemoryPriceEventOutbox() {
            private boolean taken;

            @Override
            public boolean acquire(String owner, Duration length) {
                boolean free = !taken;
                taken = true;
                return free;
            }
        };
        onlyOnce.add(List.of(event("AAPL", 1), event("AAPL", 2)));

        assertThat(new PriceEventRelay(onlyOnce, onlyOnce, this::publish).relay()).isEqualTo(new RelayResult(1, 0, 1));
    }

    private static PriceUpdatedEvent event(String ticker, int price) {
        return new PriceUpdatedEvent(ticker, BigDecimal.valueOf(price));
    }
}
