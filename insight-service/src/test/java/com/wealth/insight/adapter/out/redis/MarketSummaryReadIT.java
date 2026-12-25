package com.wealth.insight.adapter.out.redis;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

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
import com.wealth.insight.application.service.MarketDataService;
import com.wealth.insight.domain.TickerSummary;
import com.wealth.market.events.PriceUpdatedEvent;

/** The AI Insights page shows every ticker, so the summary of all of them is read together. */
@Tag("integration")
@Testcontainers
class MarketSummaryReadIT {

    private static final Instant NOW = Instant.now();

    @Container
    static final GenericContainer<?> redis = new GenericContainer<>(TestContainerImages.REDIS).withExposedPorts(6379);

    private static LettuceConnectionFactory connections;
    private static StringRedisTemplate template;
    private static MarketDataService marketData;

    @BeforeAll
    static void connect() {
        connections = new LettuceConnectionFactory(redis.getHost(), redis.getMappedPort(6379));
        connections.afterPropertiesSet();
        connections.start();
        template = new StringRedisTemplate(connections);
        marketData = new MarketDataService(new RedisPriceWindowStore(template));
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
    void everyTickerGetsItsOwnPrices() {
        record("AAPL", "100", 2);
        record("AAPL", "110", 1);
        record("MSFT", "50", 1);
        marketData.processUpdate(new PriceUpdatedEvent("OLD", new BigDecimal("7")));

        assertThat(marketData.getMarketSummary()).isEqualTo(Map.of(
                "AAPL", summary("AAPL", "110", List.of("110", "100"), "10.00"),
                "MSFT", summary("MSFT", "50", List.of("50"), null),
                "OLD", summary("OLD", "7", List.of("7"), null)));
    }

    @Test
    void withoutTickersTheSummaryIsEmpty() {
        assertThat(marketData.getMarketSummary()).isEmpty();
    }

    @Test
    void aTickerThatCannotBeReadIsLeftOut() {
        record("AAPL", "110", 1);
        record("BAD", "1", 1);
        template.delete("market:obs:BAD");
        template.opsForValue().set("market:obs:BAD", "not a sorted set");

        assertThat(marketData.getMarketSummary()).containsOnlyKeys("AAPL");
    }

    /** Each ticker took 13 commands, one after another. With 158 tickers, the page waited 12 seconds. */
    @Test
    void aFullWindowNeedsFewCommandsPerTicker() {
        for (int ticker = 0; ticker < 20; ticker++) {
            for (int hour = 10; hour >= 1; hour--) {
                record("T" + ticker, String.valueOf(100 + hour), hour);
            }
        }
        long before = commands();

        assertThat(marketData.getMarketSummary()).hasSize(20);

        // Four per ticker, and a few for finding the tickers, the connection and the counting itself
        assertThat(commands() - before).isLessThan(20 * 5);
    }

    private static void record(String ticker, String price, int hoursAgo) {
        marketData.processUpdate(new PriceUpdatedEvent(
                ticker, new BigDecimal(price), "USD", NOW.minus(Duration.ofHours(hoursAgo)), null, null));
    }

    private static TickerSummary summary(String ticker, String latest, List<String> newestFirst, String trend) {
        return new TickerSummary(ticker, new BigDecimal(latest), newestFirst.stream().map(BigDecimal::new).toList(),
                trend == null ? null : new BigDecimal(trend), null);
    }

    private static long commands() {
        return Long.parseLong(connections.getConnection().serverCommands().info("stats")
                .getProperty("total_commands_processed"));
    }
}
