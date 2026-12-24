package com.wealth.portfolio.adapter.out.fx;

import com.wealth.portfolio.application.FxProperties;
import com.wealth.portfolio.application.port.out.FxRateProvider;
import com.wealth.portfolio.domain.ExchangeRates;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.net.http.HttpClient;
import java.net.http.HttpClient.Redirect;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Exchange rates from <a href="https://open.er-api.com">open.er-api.com</a> (free, no API key), which
 * updates them once a day.
 *
 * <p>One call returns every currency. The result is kept in memory and used for an hour. If the
 * service then fails, the saved rates stay in use until they are a day old; after that there are no
 * rates, and totals are reported as partial.
 */
@Service
@Profile({"aws", "azure"})
public class OpenErApiRateProvider implements FxRateProvider {

    static final Duration REFRESH_AFTER = Duration.ofHours(1);
    static final Duration USABLE_FOR = Duration.ofHours(24);
    static final Duration CONNECT_LIMIT = Duration.ofSeconds(2);
    /** Covers the whole call, from the request to the last byte of the answer. */
    static final Duration ANSWER_LIMIT = Duration.ofSeconds(3);
    static final int FAILURES_BEFORE_PAUSE = 3;
    static final Duration PAUSE = Duration.ofSeconds(60);

    private static final Logger log = LoggerFactory.getLogger(OpenErApiRateProvider.class);

    private final RestClient restClient;
    private final Clock clock;
    private final CircuitBreaker breaker;
    private final AtomicReference<CompletableFuture<ExchangeRates>> runningFetch = new AtomicReference<>();
    private volatile SavedRates saved = new SavedRates(ExchangeRates.NONE, Instant.MIN);

    public OpenErApiRateProvider(RestClient.Builder builder, FxProperties props, Clock clock) {
        String url = "https://open.er-api.com/v6/latest/USD";
        if (props.azure() != null && props.azure().ratesUrl() != null) {
            url = props.azure().ratesUrl();
        } else if (props.aws() != null && props.aws().ratesUrl() != null) {
            url = props.aws().ratesUrl();
        }
        var requests = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(CONNECT_LIMIT).followRedirects(Redirect.NORMAL).build());
        requests.setReadTimeout(ANSWER_LIMIT);
        this.restClient = builder.baseUrl(url).requestFactory(requests).build();
        this.clock = clock;
        this.breaker = CircuitBreaker.of("exchange-rates", CircuitBreakerConfig.custom()
                .slidingWindowSize(FAILURES_BEFORE_PAUSE)
                .minimumNumberOfCalls(FAILURES_BEFORE_PAUSE)
                .failureRateThreshold(100)
                .waitDurationInOpenState(PAUSE)
                .permittedNumberOfCallsInHalfOpenState(1)
                .clock(clock)
                .build());
        breaker.getEventPublisher().onStateTransition(event ->
                log.warn("Exchange rate service: circuit breaker {}", event.getStateTransition()));
    }

    @Override
    public ExchangeRates current() {
        if (saved.isYoungerThan(REFRESH_AFTER, clock)) {
            return saved.rates();
        }
        var mine = new CompletableFuture<ExchangeRates>();
        var other = runningFetch.compareAndExchange(null, mine);
        if (other != null) {
            // One caller fetches. The others wait for its result only if there is nothing else to use.
            return saved.isYoungerThan(USABLE_FOR, clock) ? saved.rates() : other.join();
        }
        try {
            // The rates may have arrived between the first check and here.
            if (!saved.isYoungerThan(REFRESH_AFTER, clock)) {
                refresh();
            }
        } finally {
            runningFetch.set(null);
            mine.complete(saved.isYoungerThan(USABLE_FOR, clock) ? saved.rates() : ExchangeRates.NONE);
        }
        return mine.join();
    }

    private void refresh() {
        try {
            saved = new SavedRates(breaker.executeSupplier(this::fetch), clock.instant());
            log.info("Exchange rates refreshed: {} currencies", saved.rates().unitsPerUsd().size());
        } catch (CallNotPermittedException e) {
            log.debug("Exchange rate service is paused after repeated failures");
        } catch (RuntimeException e) {
            log.warn("Exchange rates could not be fetched", e);
        }
    }

    private ExchangeRates fetch() {
        Answer answer = restClient.get().retrieve().body(Answer.class);
        if (answer == null || answer.rates() == null || answer.rates().isEmpty()) {
            throw new IllegalStateException("The exchange rate service answered without rates");
        }
        return new ExchangeRates(answer.rates());
    }

    private record SavedRates(ExchangeRates rates, Instant fetchedAt) {
        boolean isYoungerThan(Duration age, Clock clock) {
            return clock.instant().minus(age).isBefore(fetchedAt);
        }
    }

    /** The part of the answer that is used. */
    record Answer(Map<String, BigDecimal> rates) {}
}
