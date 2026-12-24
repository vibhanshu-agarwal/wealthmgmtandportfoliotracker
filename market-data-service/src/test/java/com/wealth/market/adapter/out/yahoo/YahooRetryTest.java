package com.wealth.market.adapter.out.yahoo;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import io.github.resilience4j.core.functions.Either;
import io.github.resilience4j.retry.RetryRegistry;
import io.github.resilience4j.springboot.retry.autoconfigure.RetryAutoConfiguration;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

/** The Yahoo client with the retry settings of the real application.yml. Only the waits are shorter. */
class YahooRetryTest {

    @EnableConfigurationProperties(ExternalMarketDataProperties.class)
    static class Settings {
    }

    private final WireMockServer yahoo = new WireMockServer(wireMockConfig().dynamicPort());
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    // The test resources have an application.yml of their own, which would hide the real one.
    private final ApplicationContextRunner realSettings = new ApplicationContextRunner()
            .withPropertyValues("spring.config.location=file:src/main/resources/application.yml")
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withConfiguration(AutoConfigurations.of(RetryAutoConfiguration.class))
            .withUserConfiguration(Settings.class)
            .withBean(SimpleMeterRegistry.class, () -> meters)
            .withBean(YahooFinanceExternalMarketDataClient.class);

    private int cookiePort;

    @BeforeEach
    void start() {
        yahoo.start();
        cookiePort = yahoo.port();
    }

    @AfterEach
    void stop() {
        yahoo.stop();
    }

    @ParameterizedTest
    @ValueSource(ints = {429, 500, 502, 503, 504})
    void retriesTheseStatusesThreeTimes(int status) {
        yahooAnswers(aResponse().withStatus(status));

        assertThatOneBatchFails(yahoo.port());

        assertThat(quoteRequests()).isEqualTo(3);
    }

    @Test
    void retriesATimeoutThreeTimes() {
        yahooAnswers(aResponse().withStatus(200).withFixedDelay(3_000));

        assertThatOneBatchFails(yahoo.port());

        assertThat(quoteRequests()).isEqualTo(3);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void retriesAnAnswerThatStopsHalfwayThreeTimes(boolean connectionCloses) throws Exception {
        var connections = new CopyOnWriteArrayList<Socket>();
        try (var stalling = new ServerSocket(0)) {
            Thread.ofVirtual().start(() -> {
                try {
                    while (true) {
                        Socket connection = stalling.accept();
                        connections.add(connection);
                        connection.getInputStream().read(new byte[8_192]);
                        connection.getOutputStream().write(("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\n"
                                + "Content-Length: 100\r\n\r\n{\"quoteResponse\":").getBytes(UTF_8));
                        if (connectionCloses) {
                            connection.close();
                        }
                    }
                } catch (IOException closed) {
                    // The test is over.
                }
            });

            assertThatOneBatchFails(stalling.getLocalPort());
        }

        assertThat(connections).hasSize(3);
    }

    @Test
    void retriesARefusedConnectionThreeTimes() {
        int port = yahoo.port();
        yahoo.stop();

        assertThatOneBatchFails(port);

        assertThat(meters.counter("market.data.provider.requests", "provider", "yahoo", "outcome", "error").count())
                .isEqualTo(3);
    }

    @Test
    void doesNotRetryAnAnswerItCannotRead() {
        yahooAnswers(aResponse().withStatus(200).withHeader("Content-Type", "text/html").withBody("<html></html>"));

        assertThatOneBatchFails(yahoo.port());

        assertThat(quoteRequests()).isEqualTo(1);
    }

    /** After a 401 the client gets a new session and asks once more. That is not one of the retries. */
    @ParameterizedTest
    @CsvSource({"400, 1", "401, 2", "403, 1", "404, 1"})
    void doesNotRetryTheseStatuses(int status, int requests) {
        yahooAnswers(aResponse().withStatus(status));

        assertThatOneBatchFails(yahoo.port());

        assertThat(quoteRequests()).isEqualTo(requests);
    }

    @Test
    void theConfiguredRetryWaitsFiveThenTenSeconds() {
        realSettings.run(context -> {
            var retry = context.getBean(RetryRegistry.class).retry("externalMarketData").getRetryConfig();

            assertThat(retry.getMaxAttempts()).isEqualTo(3);
            assertThat(retry.getIntervalBiFunction().apply(1, Either.left(new RuntimeException()))).isEqualTo(5_000);
            assertThat(retry.getIntervalBiFunction().apply(2, Either.left(new RuntimeException()))).isEqualTo(10_000);
        });
    }

    private void assertThatOneBatchFails(int port) {
        withClient(port, client -> {
            var fetched = client.getLatestPrices(List.of("AAPL"));

            assertThat(fetched.failedBatches()).isEqualTo(1);
            assertThat(fetched.prices()).isEmpty();
        });
    }

    private void withClient(int port, Consumer<YahooFinanceExternalMarketDataClient> test) {
        realSettings.withPropertyValues(
                        "resilience4j.retry.instances.externalMarketData.waitDuration=10ms",
                        "external-market-data.timeout-ms=2000",
                        "external-market-data.base-url=http://localhost:" + port,
                        "external-market-data.cookie-url=http://localhost:" + cookiePort + "/cookie")
                .run(context -> test.accept(context.getBean(YahooFinanceExternalMarketDataClient.class)));
    }

    private void yahooAnswers(ResponseDefinitionBuilder answer) {
        yahoo.stubFor(get(urlPathEqualTo("/v7/finance/quote")).willReturn(answer));
    }

    private int quoteRequests() {
        return yahoo.findAll(getRequestedFor(urlPathEqualTo("/v7/finance/quote"))).size();
    }
}
