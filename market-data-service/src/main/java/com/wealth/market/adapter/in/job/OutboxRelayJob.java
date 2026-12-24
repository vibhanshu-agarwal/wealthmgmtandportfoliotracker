package com.wealth.market.adapter.in.job;

import java.util.concurrent.TimeUnit;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.wealth.market.application.port.in.RelayPriceEvents;

/**
 * Sends what an earlier run left behind, because it crashed or Kafka was down. Only in the web app: the daily
 * refresh is a process of its own, relays by itself, and must be able to end.
 */
@Component
@ConditionalOnWebApplication
@ConditionalOnProperty(prefix = "market-data.outbox.relay-job", name = "enabled", havingValue = "true", matchIfMissing = true)
class OutboxRelayJob {

    private final RelayPriceEvents relayPriceEvents;

    OutboxRelayJob(RelayPriceEvents relayPriceEvents) {
        this.relayPriceEvents = relayPriceEvents;
    }

    @Scheduled(initialDelay = 1, fixedDelay = 1, timeUnit = TimeUnit.MINUTES)
    void sendWaitingEvents() {
        relayPriceEvents.relay();
    }
}
