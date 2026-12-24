package com.wealth.insight.adapter.out.redis;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.RedisOperations;
import org.springframework.data.redis.core.SessionCallback;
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
        return window(read(ticker).iterator());
    }

    /**
     * Sends all commands without waiting for each answer: one after another, 158 tickers took 12 seconds.
     * A pipeline opens a connection of its own, so a single ticker is not worth one.
     */
    @Override
    public Map<String, PriceWindow> loadAll(Collection<String> tickers) {
        Iterator<Object> answers = redisTemplate.executePipelined(new SessionCallback<Object>() {
            @Override
            public <K, V> Object execute(RedisOperations<K, V> operations) {
                tickers.forEach(RedisPriceWindowStore.this::read);
                return null;
            }
        }).iterator();
        Map<String, PriceWindow> windows = new LinkedHashMap<>();
        for (String ticker : tickers) {
            windows.put(ticker, window(answers));
        }
        return windows;
    }

    /** In a pipeline these answers are still empty: {@code executePipelined} returns them, in the same order. */
    private List<Object> read(String ticker) {
        return Arrays.asList(
                redisTemplate.opsForValue().get(LATEST_KEY_PREFIX + ticker),
                redisTemplate.opsForZSet().range(OBS_KEY_PREFIX + ticker, 0, -1),
                redisTemplate.opsForHash().entries(OBS_PRICE_KEY_PREFIX + ticker),
                redisTemplate.opsForList().range(HISTORY_KEY_PREFIX + ticker, 0, WINDOW_SIZE - 1));
    }

    /** Takes the four answers of {@link #read}. */
    @SuppressWarnings("unchecked")
    private PriceWindow window(Iterator<Object> answers) {
        BigDecimal latestPrice = parsePrice((String) answers.next());
        Set<String> times = (Set<String>) answers.next(); // epoch milliseconds, oldest first
        Map<String, String> priceByTime = (Map<String, String>) answers.next();
        List<String> history = (List<String>) answers.next(); // newest first

        // Prefer the dated observations. The history is for a ticker whose events carry no time
        boolean observed = !times.isEmpty();
        List<BigDecimal> prices = new ArrayList<>();
        for (String price : observed ? times.stream().map(priceByTime::get).toList() : history) {
            BigDecimal parsed = parsePrice(price);
            if (parsed != null) prices.add(parsed);
        }
        if (observed) Collections.reverse(prices);
        return new PriceWindow(latestPrice, prices, observed);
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
