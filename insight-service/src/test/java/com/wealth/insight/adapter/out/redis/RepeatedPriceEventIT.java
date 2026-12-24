package com.wealth.insight.adapter.out.redis;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.wealth.insight.TestContainerImages;
import com.wealth.insight.application.port.out.PriceWindowStore.PriceWindow;
import com.wealth.market.events.PriceUpdatedEvent;

/** Kafka may deliver an event twice or late (ADR-007). Neither may change what a reader sees as current. */
@Tag("integration")
@Testcontainers
class RepeatedPriceEventIT {

    private static final Instant NOW = Instant.now().truncatedTo(ChronoUnit.MILLIS);

    @Container
    static final GenericContainer<?> redis = new GenericContainer<>(TestContainerImages.REDIS).withExposedPorts(6379);

    private static LettuceConnectionFactory connections;
    private static StringRedisTemplate template;
    private static RedisPriceWindowStore store;

    @BeforeAll
    static void connect() {
        connections = new LettuceConnectionFactory(redis.getHost(), redis.getMappedPort(6379));
        connections.afterPropertiesSet();
        connections.start();
        template = new StringRedisTemplate(connections);
        store = new RedisPriceWindowStore(template);
    }

    @AfterAll
    static void disconnect() {
        connections.destroy();
    }

    @BeforeEach
    void emptyRedis() {
        connections.getConnection().serverCommands().flushAll();
    }

    @Test
    void aRepeatedEventChangesNothing() {
        store.record(event("100", hoursAgo(2)));
        store.record(event("110", hoursAgo(1)));
        Map<String, Object> before = everythingAbout("AAPL");

        store.record(event("110", hoursAgo(1)));
        store.record(event("100", hoursAgo(2)));
        store.record(event("999", hoursAgo(1)));

        assertThat(everythingAbout("AAPL")).isEqualTo(before);
    }

    @Test
    void aLateEventDoesNotReplaceTheNewerPrice() {
        store.record(event("110", hoursAgo(1)));
        store.record(event("100", hoursAgo(2)));

        assertThat(store.load("AAPL").latestPrice()).isEqualByComparingTo("110");
        assertThat(template.opsForList().range(RedisPriceWindowStore.HISTORY_KEY_PREFIX + "AAPL", 0, -1))
                .containsExactly("110");
        assertThat(lastSeen("AAPL")).isEqualTo((double) hoursAgo(1).toEpochMilli());
    }

    @Test
    void aLateEventStillFillsTheWindow() {
        store.record(event("100", hoursAgo(3)));
        store.record(event("120", hoursAgo(1)));
        store.record(event("110", hoursAgo(2)));

        assertThat(store.load("AAPL")).isEqualTo(new PriceWindow(new BigDecimal("120"),
                List.of(new BigDecimal("120"), new BigDecimal("110"), new BigDecimal("100")), true));
    }

    @Test
    void theWindowKeepsTheTenNewest() {
        for (int hour = 12; hour >= 1; hour--) {
            store.record(event(String.valueOf(100 + hour), hoursAgo(hour)));
        }
        store.record(event("500", hoursAgo(20)));

        List<BigDecimal> newestTen = IntStream.rangeClosed(1, 10).mapToObj(hour -> new BigDecimal(100 + hour)).toList();
        assertThat(store.load("AAPL").newestFirst()).isEqualTo(newestTen);
        assertThat(template.opsForHash().size(RedisPriceWindowStore.OBS_PRICE_KEY_PREFIX + "AAPL")).isEqualTo(10);
        assertThat(template.opsForList().size(RedisPriceWindowStore.HISTORY_KEY_PREFIX + "AAPL")).isEqualTo(10);
    }

    @Test
    void aReplayDoesNotMakeAStaleTickerLookCurrent() {
        store.record(event("100", hoursAgo(51)));
        assertThat(store.recentTickers()).isEmpty();

        store.record(event("100", hoursAgo(51)));
        assertThat(store.recentTickers()).isEmpty();
    }

    /** The daily job may fail once: a price of yesterday morning is old, but still the current one. */
    @Test
    void aTickerSurvivesOneMissedRefresh() {
        store.record(event("100", hoursAgo(49)));

        assertThat(store.recentTickers()).containsExactly("AAPL");
    }

    @Test
    void aClockThatRunsAheadDoesNotHideTheTicker() {
        store.record(event("100", NOW.plus(Duration.ofMinutes(5))));

        assertThat(store.recentTickers()).containsExactly("AAPL");
    }

    @Test
    void anEventWithoutATimeCountsOnlyUntilADatedOneExists() {
        store.record(new PriceUpdatedEvent("AAPL", new BigDecimal("90")));
        assertThat(store.load("AAPL").latestPrice()).isEqualByComparingTo("90");
        assertThat(store.recentTickers()).containsExactly("AAPL");

        store.record(event("100", hoursAgo(1)));
        store.record(new PriceUpdatedEvent("AAPL", new BigDecimal("80")));

        assertThat(store.load("AAPL").latestPrice()).isEqualByComparingTo("100");
    }

    private static PriceUpdatedEvent event(String price, Instant observedAt) {
        return new PriceUpdatedEvent("AAPL", new BigDecimal(price), "USD", observedAt, null, null);
    }

    private static Instant hoursAgo(int hours) {
        return NOW.minus(hours, ChronoUnit.HOURS);
    }

    private static Double lastSeen(String ticker) {
        return template.opsForZSet().score(RedisPriceWindowStore.TRACKED_TICKERS_KEY, ticker);
    }

    private static Map<String, Object> everythingAbout(String ticker) {
        return Map.of(
                "latest", template.opsForValue().get(RedisPriceWindowStore.LATEST_KEY_PREFIX + ticker),
                "observations", template.opsForZSet().rangeWithScores(RedisPriceWindowStore.OBS_KEY_PREFIX + ticker, 0, -1),
                "prices", template.opsForHash().entries(RedisPriceWindowStore.OBS_PRICE_KEY_PREFIX + ticker),
                "history", template.opsForList().range(RedisPriceWindowStore.HISTORY_KEY_PREFIX + ticker, 0, -1),
                "lastSeen", lastSeen(ticker));
    }
}
