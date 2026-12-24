package com.wealth.market.adapter.in.job;

import com.wealth.market.TestContainerImages;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.matching;
import static com.github.tomakehurst.wiremock.client.WireMock.notMatching;
import static com.github.tomakehurst.wiremock.client.WireMock.stubFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.matching.StringValuePattern;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.ConfluentKafkaContainer;
import org.testcontainers.mongodb.MongoDBContainer;

/**
 * Forked-process integration test for {@link MarketDataRefreshJobRunner}.
 *
 * <p>Uses a real {@code System.exit} path in a child JVM so the Gradle test runner is not
 * terminated. Requires the {@code market-data.boot.jar} system property (wired from the
 * {@code integrationTest} Gradle task).
 */
@Tag("integration")
@Testcontainers
class MarketDataRefreshJobRunnerProcessIT {

    @Container
    static final MongoDBContainer mongo = TestContainerImages.mongo();

    @Container
    static final ConfluentKafkaContainer kafka =
            new ConfluentKafkaContainer(TestContainerImages.KAFKA);

    static WireMockServer wireMockServer;

    @BeforeAll
    static void startWireMock() {
        wireMockServer = new WireMockServer(0);
        wireMockServer.start();
        WireMock.configureFor("localhost", wireMockServer.port());

        String responseBody = """
            {
              "quoteResponse": {
                "result": [
                  {"symbol": "AAPL", "regularMarketPrice": 150.0},
                  {"symbol": "MSFT", "regularMarketPrice": 300.0}
                ]
              }
            }
            """;

        stubFor(get(urlPathEqualTo("/v7/finance/quote"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody(responseBody)));
    }

    @AfterAll
    static void stopWireMock() {
        if (wireMockServer != null) {
            wireMockServer.stop();
        }
    }

    @Test
    void forkedRunnerExitsZeroAfterSuccessfulRefresh() throws Exception {
        int exitCode = runForkedRunner(kafka.getBootstrapServers(), false, null).exitCode();
        assertThat(exitCode).isZero();
    }

    @Test
    void forkedRunnerExitsOneWhenKafkaPublishFails() throws Exception {
        int exitCode = runForkedRunner(
                kafka.getBootstrapServers(),
                true,
                "org.apache.kafka.common.serialization.ByteArraySerializer")
                .exitCode();
        assertThat(exitCode).isEqualTo(1);
    }

    /** What the outbox is for: a day without Kafka fails the job, and the next run catches up. */
    @Test
    void aRunWithoutKafkaIsCaughtUpByTheNextOne() throws Exception {
        // Shorter limits, only to save time: Spring looks for the broker at startup and before the first send.
        ForkedRun withoutKafka = runForkedRunner("localhost:1", true, null, false,
                "-Dspring.kafka.admin.properties.request.timeout.ms=2000",
                "-Dspring.kafka.admin.properties.default.api.timeout.ms=2000");
        ForkedRun nextDay = runForkedRunner(kafka.getBootstrapServers(), false, null);

        assertThat(withoutKafka.exitCode()).isEqualTo(1);
        assertThat(withoutKafka.output()).contains("Not every price event reached Kafka: waiting=2 parked=0");
        assertThat(nextDay.exitCode()).isZero();
        assertThat(nextDay.output()).contains("Price event relay: sent=4 parked=0 waiting=0");
    }

    @Test
    void aFailedBatchFailsTheRunButKeepsTheGoodOne() throws Exception {
        var otherBatches = wireMockServer.stubFor(get(urlPathEqualTo("/v7/finance/quote")).atPriority(1)
                .withQueryParam("symbols", notMatching("(.*,)?AAPL(,.*)?"))
                .willReturn(aResponse().withStatus(503)));
        wireMockServer.resetRequests();
        try {
            ForkedRun run = runForkedRunner(kafka.getBootstrapServers(), false, null, false,
                    "-Dresilience4j.retry.instances.externalMarketData.waitDuration=100ms");

            assertThat(run.exitCode()).isEqualTo(1);
            assertThat(run.output()).contains("updated=2,", "Price event relay: sent=2 parked=0 waiting=0")
                    .containsPattern("IncompleteRefreshException: \\d batch\\(es\\) failed at Yahoo");
            assertThat(quoteRequests(matching("(.*,)?AAPL(,.*)?"))).as("requests for the good batch").hasSize(1);
            assertThat(quoteRequests(notMatching("(.*,)?AAPL(,.*)?"))).as("requests for the others")
                    .isNotEmpty().allSatisfy((symbols, requests) -> assertThat(requests).hasSize(3));
        } finally {
            wireMockServer.removeStub(otherBatches);
        }
    }

    private static Map<String, List<LoggedRequest>> quoteRequests(StringValuePattern symbols) {
        return wireMockServer.findAll(getRequestedFor(urlPathEqualTo("/v7/finance/quote")).withQueryParam("symbols", symbols))
                .stream().collect(Collectors.groupingBy(request -> request.queryParameter("symbols").firstValue()));
    }

    @Test
    void forkedRunnerExitsZeroWhenRefreshSucceedsAndSpanFlushFails() throws Exception {
        ForkedRun result = runForkedRunner(kafka.getBootstrapServers(), false, null, true);
        assertThat(result.exitCode()).isZero();
        assertThat(result.output()).contains("Failed to export spans");
    }

    @Test
    void forkedRunnerExitsOneWhenKafkaPublishFailsAndSpanFlushFails() throws Exception {
        ForkedRun result = runForkedRunner(
                kafka.getBootstrapServers(),
                true,
                "org.apache.kafka.common.serialization.ByteArraySerializer",
                true);
        assertThat(result.exitCode()).isEqualTo(1);
        assertThat(result.output()).contains("Failed to export spans");
    }

    private record ForkedRun(int exitCode, String output) {}

    private static ForkedRun runForkedRunner(
            String kafkaBootstrapServers,
            boolean injectPublishFailure,
            String valueSerializerOverride) throws Exception {
        return runForkedRunner(kafkaBootstrapServers, injectPublishFailure, valueSerializerOverride, false);
    }

    private static ForkedRun runForkedRunner(
            String kafkaBootstrapServers,
            boolean injectPublishFailure,
            String valueSerializerOverride,
            boolean failSpanFlush,
            String... settings) throws Exception {
        String bootJar = System.getProperty("market-data.boot.jar");
        assertThat(bootJar)
                .as("integrationTest task must set market-data.boot.jar to the bootJar output")
                .isNotBlank();
        assertThat(Files.exists(Path.of(bootJar))).isTrue();

        String java = ProcessHandle.current().info().command().orElse("java");
        List<String> command = new ArrayList<>();
        command.add(java);
        command.add("-Duser.timezone=Asia/Kolkata");
        command.add("-Dspring.main.web-application-type=none");
        command.add("-Dmarket-data.job-runner.enabled=true");
        command.add("-Dmarket-data.refresh.enabled=false");
        command.add("-Dmarket-data.seed.enabled=false");
        command.add("-Dmarket-data.baseline-seed.enabled=false");
        command.add("-Dmarket.seed.enabled=false");
        if (failSpanFlush) {
            command.add("-Dmanagement.tracing.export.enabled=true");
            command.add("-Dmanagement.opentelemetry.tracing.export.otlp.transport=grpc");
            command.add("-Dmanagement.opentelemetry.tracing.export.otlp.endpoint=http://127.0.0.1:1");
            command.add("-Dmanagement.opentelemetry.tracing.export.otlp.connect-timeout=1s");
        } else {
            command.add("-Dmanagement.tracing.export.enabled=false");
        }
        command.add("-Dmanagement.otlp.metrics.export.enabled=false");
        command.add("-Dspring.mongodb.uri=" + mongo.getReplicaSetUrl());
        command.add("-Dspring.kafka.bootstrap-servers=" + kafkaBootstrapServers);
        if (valueSerializerOverride != null) {
            command.add("-Dspring.kafka.producer.value-serializer=" + valueSerializerOverride);
        }
        command.add("-Dexternal-market-data.base-url=http://127.0.0.1:" + wireMockServer.port());
        command.addAll(List.of(settings));
        command.add("-jar");
        command.add(bootJar);

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(true);
        Process process = builder.start();

        StringBuilder output = new StringBuilder();
        Thread outputDrain = new Thread(() -> {
            try (var reader = new BufferedReader(
                    new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    output.append(line).append(System.lineSeparator());
                }
            } catch (Exception ignored) {
                // Process may close the stream while shutting down.
            }
        }, "market-data-runner-output-drain");
        outputDrain.setDaemon(true);
        outputDrain.start();

        long timeoutSeconds = injectPublishFailure ? 90 : 180;
        if (failSpanFlush) {
            timeoutSeconds += 30;
        }
        boolean finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS);
        process.destroyForcibly();
        outputDrain.join(5_000);

        String processOutput = output.toString();
        assertThat(finished)
                .as("forked runner did not exit within %ds; output so far:\n%s", timeoutSeconds, processOutput)
                .isTrue();
        int exitCode = process.exitValue();

        assertThat(exitCode)
                .as("forked runner output:\n%s", processOutput)
                .isIn(0, 1);
        return new ForkedRun(exitCode, processOutput);
    }
}
