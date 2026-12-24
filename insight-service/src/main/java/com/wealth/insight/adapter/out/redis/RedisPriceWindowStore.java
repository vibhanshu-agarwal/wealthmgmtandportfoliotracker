package com.wealth.insight.adapter.out.redis;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import com.wealth.insight.application.port.out.PriceWindowStore;
import com.wealth.market.events.PriceUpdatedEvent;

/**
 * Keeps the market prices the insights are built from. Per ticker:
 * <ul>
 *   <li>{@code market:latest:{ticker}}: the price of the newest observation</li>
 *   <li>{@code market:obs:{ticker}}: a sorted set of the last {@link #WINDOW_SIZE} observation times.
 *       A ticker and a time identify an observation, so the same time with another price is a repeat,
 *       and a new time with the same price is a new observation</li>
 *   <li>{@code market:obs:price:{ticker}}: a hash with the price of each of these times</li>
 *   <li>{@code market:history:{ticker}}: the last prices, newest first. Only read for a ticker whose events
 *       carry no time</li>
 * </ul>
 * {@code market:tracked-tickers} holds the time of each ticker's newest observation. It answers which
 * tickers are current without {@code KEYS}, which would scan the whole store.
 */
@Component
public class RedisPriceWindowStore implements PriceWindowStore {

    private static final Logger log = LoggerFactory.getLogger(RedisPriceWindowStore.class);

    public static final String LATEST_KEY_PREFIX    = "market:latest:";
    public static final String OBS_KEY_PREFIX       = "market:obs:";
    static final String OBS_PRICE_KEY_PREFIX = "market:obs:price:";
    public static final String HISTORY_KEY_PREFIX   = "market:history:";
    public static final String TRACKED_TICKERS_KEY  = "market:tracked-tickers";
    public static final int WINDOW_SIZE = 10;

    /**
     * A ticker without a newer observation is no longer current. The limit is the one portfolio-service uses
     * for the same question. With one refresh a day, it allows one refresh to fail.
     */
    static final Duration STALE_TICKER_TTL = Duration.ofHours(50);

    private static final RedisScript<Long> RECORD_PRICE =
            RedisScript.of(new ClassPathResource("redis/record-price.lua"), Long.class);

    private final StringRedisTemplate redisTemplate;

    public RedisPriceWindowStore(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    /** A repeated event changes nothing. A late one fills the window, but never replaces a newer price. */
    @Override
    public void record(PriceUpdatedEvent event) {
        String ticker = event.ticker();
        long now = System.currentTimeMillis();
        Long used = redisTemplate.execute(RECORD_PRICE,
                List.of(LATEST_KEY_PREFIX + ticker, OBS_KEY_PREFIX + ticker, OBS_PRICE_KEY_PREFIX + ticker,
                        HISTORY_KEY_PREFIX + ticker, TRACKED_TICKERS_KEY),
                ticker,
                event.newPrice().toPlainString(),
                event.observedAt() == null ? "" : String.valueOf(event.observedAt().toEpochMilli()),
                String.valueOf(now),
                String.valueOf(now - STALE_TICKER_TTL.toMillis()),
                String.valueOf(WINDOW_SIZE));
        log.debug("Price event for {}: used={}", ticker, used);
    }

    /** Without an upper bound, so a clock that runs ahead does not hide a ticker. */
    @Override
    public Set<String> recentTickers() {
        double staleBefore = System.currentTimeMillis() - STALE_TICKER_TTL.toMillis();
        Set<String> tickers = redisTemplate.opsForZSet()
                .rangeByScore(TRACKED_TICKERS_KEY, staleBefore, Double.POSITIVE_INFINITY);
        return tickers == null ? Set.of() : tickers;
    }

    @Override
    public PriceWindow load(String ticker) {
        BigDecimal latestPrice = parsePrice(
                redisTemplate.opsForValue().get(LATEST_KEY_PREFIX + ticker));

        // Prefer the observation ZSET: each member is a distinct observedAt.
        // Fall back to legacy history list if no observation ZSET exists (old-shape events).
        String obsZsetKey  = OBS_KEY_PREFIX + ticker;
        String obsPriceKey = OBS_PRICE_KEY_PREFIX + ticker;
        Long obsCount = redisTemplate.opsForZSet().zCard(obsZsetKey);

        if (obsCount != null && obsCount > 0) {
            // Members are epoch-millisecond strings, oldest first
            Set<String> obsMembers = redisTemplate.opsForZSet().range(obsZsetKey, 0, -1);
            if (obsMembers != null && !obsMembers.isEmpty()) {
                List<BigDecimal> priceHistory = new ArrayList<>();
                for (String member : obsMembers) {
                    // Prices are stored in the companion hash (not embedded in the member)
                    Object raw = redisTemplate.opsForHash().get(obsPriceKey, member);
                    BigDecimal parsed = parsePrice(raw != null ? raw.toString() : null);
                    if (parsed != null) priceHistory.add(parsed);
                }
                // Reverse so newest is at index 0 (consistent with legacy history ordering)
                Collections.reverse(priceHistory);

                return new PriceWindow(latestPrice, priceHistory, true);
            }
        }

        // Fallback: legacy history list (old-shape events without observedAt)
        List<String> rawHistory = redisTemplate.opsForList()
                .range(HISTORY_KEY_PREFIX + ticker, 0, WINDOW_SIZE - 1);

        if (rawHistory == null || rawHistory.isEmpty()) {
            return new PriceWindow(latestPrice, Collections.emptyList(), false);
        }

        List<BigDecimal> priceHistory = new ArrayList<>();
        for (String s : rawHistory) {
            BigDecimal parsed = parsePrice(s);
            if (parsed != null) {
                priceHistory.add(parsed);
            }
        }

        return new PriceWindow(latestPrice, priceHistory, false);
    }

    /**
     * Safely parses a price string from Redis. Returns null for null, blank, or malformed values.
     */
    BigDecimal parsePrice(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return new BigDecimal(value);
        } catch (NumberFormatException e) {
            log.warn("Skipping malformed price value in Redis: '{}'", value);
            return null;
        }
    }
}
