package com.wealth.portfolio.adapter.out.fx;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.wealth.portfolio.application.FxProperties;
import com.wealth.portfolio.application.service.composition.MutableClock;
import com.wealth.portfolio.domain.ExchangeRates;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;

import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.serverError;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/** {@link OpenErApiRateProvider} against a real HTTP server and a clock that the tests move. */
@Tag("integration")
class OpenErApiRateProviderIntegrationTest {

    private static final String PATH = "/v6/latest/USD";
    private static final int CALLERS = 20;

    private WireMockServer rateService;
    private MutableClock clock;
    private OpenErApiRateProvider provider;

    @BeforeEach
    void setUp() {
        rateService = new WireMockServer(wireMockConfig().dynamicPort());
        rateService.start();
        clock = new MutableClock(Instant.parse("2026-12-24T10:00:00Z"));
        String url = "http://localhost:" + rateService.port() + PATH;
        provider = new OpenErApiRateProvider(RestClient.builder(),
                new FxProperties("USD", null, new FxProperties.AwsProperties(url), null), clock);
        serviceAnswers(rates("0.80"));
    }

    @AfterEach
    void tearDown() {
        rateService.stop();
    }

    @Test
    void ratesAreFetchedAgainAfterAnHour() {
        assertThat(euroInDollars()).isEqualTo("1.25");
        serviceAnswers(rates("0.50"));

        pass(Duration.ofMinutes(59));
        assertThat(euroInDollars()).isEqualTo("1.25");
        assertThat(calls()).isEqualTo(1);

        pass(Duration.ofMinutes(1));
        assertThat(euroInDollars()).isEqualTo("2");
        assertThat(calls()).isEqualTo(2);
    }

    @Test
    void savedRatesAreUsedForADayAndNotLonger() {
        assertThat(euroInDollars()).isEqualTo("1.25");
        serviceAnswers(serverError());

        pass(Duration.ofHours(24).minusSeconds(1));
        assertThat(euroInDollars()).isEqualTo("1.25");

        pass(Duration.ofSeconds(1));
        assertThat(provider.current()).isEqualTo(ExchangeRates.NONE);
    }

    @Test
    void aFailedFetchIsNotRemembered() {
        serviceAnswers(serverError());
        assertThat(provider.current()).isEqualTo(ExchangeRates.NONE);

        serviceAnswers(rates("0.80"));
        assertThat(euroInDollars()).isEqualTo("1.25");
    }

    @Test
    void anAnswerWithoutRatesIsAFailureAndDoesNotReplaceTheSavedRates() {
        assertThat(euroInDollars()).isEqualTo("1.25");
        serviceAnswers(okJson("{\"result\": \"error\"}"));

        pass(Duration.ofHours(1));
        assertThat(euroInDollars()).isEqualTo("1.25");
        assertThat(calls()).isEqualTo(2);
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void afterThreeFailuresTheServiceIsNotCalledForAMinute(CapturedOutput output) {
        serviceAnswers(serverError());
        for (int i = 0; i < 5; i++) {
            assertThat(provider.current()).isEqualTo(ExchangeRates.NONE);
        }
        assertThat(calls()).isEqualTo(3);
        assertThat(output).containsOnlyOnce("from CLOSED to OPEN");

        serviceAnswers(rates("0.80"));
        pass(Duration.ofSeconds(61));
        assertThat(euroInDollars()).isEqualTo("1.25");
    }

    @Test
    void manyRequestsCauseOneFetch() {
        serviceAnswers(rates("0.80").withFixedDelay(500));

        assertThat(ratesOfManyCallers()).hasSize(CALLERS)
                .allSatisfy(rates -> assertThat(rates.rate("EUR", "USD")).isEqualByComparingTo("1.25"));
        assertThat(calls()).isEqualTo(1);
    }

    @Test
    void aStalledRateServiceAnswersWithinTheLimit_alsoForManyRequests() {
        // Some bytes arrive all the time, so a limit on the wait for the first byte would not help.
        serviceAnswers(rates("0.80").withChunkedDribbleDelay(20, 8_000));

        long start = System.nanoTime();
        assertThat(ratesOfManyCallers()).hasSize(CALLERS).containsOnly(ExchangeRates.NONE);

        assertThat(Duration.ofNanos(System.nanoTime() - start))
                .isLessThan(OpenErApiRateProvider.ANSWER_LIMIT.plusSeconds(2));
        assertThat(calls()).isEqualTo(1);
    }

    @Test
    void whileOneRequestFetches_theOthersUseTheSavedRatesAtOnce() {
        assertThat(euroInDollars()).isEqualTo("1.25");
        serviceAnswers(rates("0.50").withFixedDelay(2_000));
        pass(Duration.ofHours(1));

        CompletableFuture<String> fetching = CompletableFuture.supplyAsync(this::euroInDollars);
        await().until(() -> calls() == 2);

        assertThat(euroInDollars()).isEqualTo("1.25");
        assertThat(fetching).isNotDone();
        assertThat(fetching.join()).isEqualTo("2");
    }

    private void serviceAnswers(ResponseDefinitionBuilder answer) {
        rateService.stubFor(get(PATH).willReturn(answer));
    }

    private static ResponseDefinitionBuilder rates(String eurosPerDollar) {
        return okJson("{\"result\": \"success\", \"rates\": {\"USD\": 1, \"EUR\": " + eurosPerDollar + "}}");
    }

    private String euroInDollars() {
        return provider.current().rate("EUR", "USD").stripTrailingZeros().toPlainString();
    }

    private void pass(Duration time) {
        clock.set(clock.instant().plus(time));
    }

    private int calls() {
        return rateService.findAll(getRequestedFor(urlEqualTo(PATH))).size();
    }

    private List<ExchangeRates> ratesOfManyCallers() {
        try (var threads = Executors.newFixedThreadPool(CALLERS)) {
            var answers = IntStream.range(0, CALLERS)
                    .mapToObj(i -> CompletableFuture.supplyAsync(provider::current, threads))
                    .toList();
            return answers.stream().map(CompletableFuture::join).toList();
        }
    }
}
