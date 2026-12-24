package com.wealth.insight.adapter.out.ai;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.ai.model.chat.client.autoconfigure.ChatClientAutoConfiguration;
import org.springframework.ai.model.openai.autoconfigure.OpenAiChatAutoConfiguration;
import org.springframework.ai.model.tool.autoconfigure.ToolCallingAutoConfiguration;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.github.tomakehurst.wiremock.http.Fault;
import com.wealth.insight.domain.AdvisorUnavailableException;
import com.wealth.insight.domain.CompactCatalog;
import com.wealth.insight.domain.LlmResolutionException;
import com.wealth.insight.domain.TickerSummary;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;

/** Both OpenAI clients, with the real settings of the azure-ai profile, against a server that misbehaves. */
@Tag("integration")
@SpringBootTest(
        classes = {AzureOpenAiAuthConfig.class, AzureOpenAiCircuitBreaker.class,
                AzureOpenAiAssetResolutionClient.class, AzureOpenAiInsightService.class},
        webEnvironment = SpringBootTest.WebEnvironment.NONE)
@ImportAutoConfiguration({ToolCallingAutoConfiguration.class, OpenAiChatAutoConfiguration.class,
        ChatClientAutoConfiguration.class})
@ActiveProfiles("azure-ai")
@ExtendWith(OutputCaptureExtension.class)
class AzureOpenAiFailureIT {

    private static final WireMockServer openAi = new WireMockServer(wireMockConfig().dynamicPort());
    private static final CompactCatalog CATALOG = new CompactCatalog(List.of(), "test");
    private static final TickerSummary SUMMARY =
            new TickerSummary("AAPL", new BigDecimal("180.00"), List.of(new BigDecimal("180.00")), null, null);

    @DynamicPropertySource
    static void openAiAddress(DynamicPropertyRegistry registry) {
        openAi.start();
        registry.add("AZURE_OPENAI_ENDPOINT", () -> "http://localhost:" + openAi.port());
        registry.add("OPENAI_API_KEY", () -> "wiremock-key");
    }

    @AfterAll
    static void stop() {
        openAi.stop();
    }

    @Autowired
    private AzureOpenAiAssetResolutionClient questions;
    @Autowired
    private AzureOpenAiInsightService sentiment;
    @Autowired
    private CircuitBreaker breaker;

    @BeforeEach
    void reset() {
        openAi.resetAll();
        breaker.reset();
    }

    @Test
    void aStalledModelAnswersWithinTheLimit() {
        // Some bytes arrive all the time, so a limit on the wait for the next byte would not help.
        openAiAnswers(okJson(answer("AAPL is Bullish.")).withChunkedDribbleDelay(20, 40_000));

        long start = System.nanoTime();
        LlmResolutionException failure = askQuestion();

        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(25));
        assertThat(failure.getKind()).isEqualTo(LlmResolutionException.Kind.TIMEOUT);
        assertThat(calls()).as("no second attempt").isEqualTo(1);
        assertThat(breaker.getMetrics().getNumberOfFailedCalls()).as("counts as a failure").isEqualTo(1);
    }

    @ParameterizedTest
    @MethodSource("serviceFailures")
    void afterFiveFailuresTheModelIsNotCalled(ResponseDefinitionBuilder failure, CapturedOutput output) {
        openAiAnswers(failure);
        askQuestion();
        askForSentiment();
        askQuestion();
        askForSentiment();
        assertThat(breaker.getState()).isEqualTo(CircuitBreaker.State.CLOSED);
        askQuestion();
        int callsBefore = calls();

        assertThat(askQuestion().getKind()).isEqualTo(LlmResolutionException.Kind.UNAVAILABLE);
        assertThat(askForSentiment()).isNotNull();

        assertThat(calls()).isEqualTo(callsBefore);
        assertThat(output).contains("Azure OpenAI: circuit breaker State transition from CLOSED to OPEN");
    }

    static Stream<ResponseDefinitionBuilder> serviceFailures() {
        return Stream.of(
                aResponse().withStatus(429).withHeader("Retry-After", "30"),
                aResponse().withStatus(503),
                aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER));
    }

    @Test
    void theBreakerClosesAgain() {
        assertThat(breaker.getCircuitBreakerConfig().getWaitIntervalFunctionInOpenState().apply(1)).isEqualTo(60_000L);
        breaker.transitionToOpenState();
        breaker.transitionToHalfOpenState();
        openAiAnswers(okJson(answer("AAPL is Bullish.")));

        assertThat(sentiment.getSentiment("AAPL", SUMMARY)).isEqualTo("AAPL is Bullish.");
        assertThat(breaker.getState()).isEqualTo(CircuitBreaker.State.HALF_OPEN);
        assertThat(sentiment.getSentiment("AAPL", SUMMARY)).isEqualTo("AAPL is Bullish.");

        assertThat(breaker.getState()).isEqualTo(CircuitBreaker.State.CLOSED);
    }

    @Test
    void anUnreadableAnswerDoesNotOpenTheBreaker() {
        openAiAnswers(okJson(answer("this is not the JSON we asked for")));
        for (int i = 0; i < 5; i++) {
            askQuestion();
        }
        openAiAnswers(okJson("not JSON at all"));
        for (int i = 0; i < 5; i++) {
            askQuestion();
        }
        openAiAnswers(aResponse().withStatus(400));
        for (int i = 0; i < 5; i++) {
            askQuestion();
        }

        assertThat(breaker.getState()).isEqualTo(CircuitBreaker.State.CLOSED);
        assertThat(calls()).isEqualTo(15);
    }

    private LlmResolutionException askQuestion() {
        return catchThrowableOfType(LlmResolutionException.class, () -> questions.resolve("Tell me about Apple", CATALOG));
    }

    private AdvisorUnavailableException askForSentiment() {
        return catchThrowableOfType(AdvisorUnavailableException.class, () -> sentiment.getSentiment("AAPL", SUMMARY));
    }

    private static void openAiAnswers(ResponseDefinitionBuilder answer) {
        openAi.stubFor(post(anyUrl()).willReturn(answer));
    }

    private static int calls() {
        return openAi.countRequestsMatching(postRequestedFor(anyUrl()).build()).getCount();
    }

    private static String answer(String text) {
        return """
                {"id": "1", "object": "chat.completion", "created": 1, "model": "gpt-4o-mini",
                 "choices": [{"index": 0, "finish_reason": "stop", "logprobs": null,
                              "message": {"role": "assistant", "content": "%s", "refusal": null}}],
                 "usage": {"prompt_tokens": 1, "completion_tokens": 1, "total_tokens": 2}}
                """.formatted(text);
    }
}
