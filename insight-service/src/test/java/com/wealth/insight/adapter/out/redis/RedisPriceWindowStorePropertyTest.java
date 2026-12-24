package com.wealth.insight.adapter.out.redis;

import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.ZSetOperations;

import java.math.BigDecimal;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** A malformed price in Redis never fails a read. */
class RedisPriceWindowStorePropertyTest {

    private final StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
    private final RedisPriceWindowStore store = new RedisPriceWindowStore(redisTemplate);

    @Test
    @SuppressWarnings("unchecked")
    void load_skipsAMalformedPrice_andKeepsTheOthers() {
        ValueOperations<String, String> values = mock(ValueOperations.class);
        ZSetOperations<String, String> zSets = mock(ZSetOperations.class);
        HashOperations<String, Object, Object> hashes = mock(HashOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(values);
        when(redisTemplate.opsForZSet()).thenReturn(zSets);
        when(redisTemplate.opsForHash()).thenReturn(hashes);
        when(values.get("market:latest:AAPL")).thenReturn("103");
        when(zSets.zCard("market:obs:AAPL")).thenReturn(3L);
        when(zSets.range("market:obs:AAPL", 0, -1)).thenReturn(new LinkedHashSet<>(List.of("1", "2", "3")));
        when(hashes.get("market:obs:price:AAPL", "1")).thenReturn("101");
        when(hashes.get("market:obs:price:AAPL", "2")).thenReturn("not-a-number");
        when(hashes.get("market:obs:price:AAPL", "3")).thenReturn("103");

        assertThat(store.load("AAPL")).isEqualTo(new RedisPriceWindowStore.PriceWindow(
                new BigDecimal("103"), List.of(new BigDecimal("103"), new BigDecimal("101")), true));
    }

    @RepeatedTest(100)
    void parsePrice_randomStrings_neverThrows() {
        String input = randomPriceInput();
        assertThatCode(() -> store.parsePrice(input)).doesNotThrowAnyException();
        BigDecimal result = store.parsePrice(input);
        // result is either a valid BigDecimal or null — never an exception
        if (result != null) {
            assertThat(result).isNotNull();
        }
    }

    @Test
    void parsePrice_null_returnsNull() {
        assertThat(store.parsePrice(null)).isNull();
    }

    @Test
    void parsePrice_blank_returnsNull() {
        assertThat(store.parsePrice("   ")).isNull();
    }

    @Test
    void parsePrice_validNumber_returnsBigDecimal() {
        assertThat(store.parsePrice("123.45")).isEqualByComparingTo(new BigDecimal("123.45"));
    }

    @Test
    void parsePrice_garbage_returnsNull() {
        assertThat(store.parsePrice("not-a-number")).isNull();
    }

    // --- Helpers ---

    private static String randomPriceInput() {
        ThreadLocalRandom rng = ThreadLocalRandom.current();
        return switch (rng.nextInt(7)) {
            case 0 -> null;
            case 1 -> "";
            case 2 -> "   ";
            case 3 -> String.valueOf(rng.nextDouble(-10000, 10000));
            case 4 -> "abc" + rng.nextInt();
            case 5 -> String.valueOf(rng.nextInt());
            default -> "\u0000\uFFFF\t\n";
        };
    }
}
