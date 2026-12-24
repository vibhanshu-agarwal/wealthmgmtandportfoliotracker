package com.wealth.insight.adapter.out.ai;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.openai.errors.OpenAIInvalidDataException;
import com.openai.errors.OpenAIIoException;
import com.openai.errors.OpenAIServiceException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.NestedExceptionUtils;

import java.io.IOException;
import java.time.Duration;

/**
 * One circuit breaker for everything that calls Azure OpenAI. Answering questions and sentiment use the same
 * deployment, so a failure of one says something about the other. While the breaker is open, both fail at once,
 * and the callers answer without the model.
 */
@Configuration
@Profile("azure-ai")
class AzureOpenAiCircuitBreaker {

    private static final Logger log = LoggerFactory.getLogger(AzureOpenAiCircuitBreaker.class);

    @Bean
    CircuitBreaker azureOpenAiBreaker() {
        CircuitBreaker breaker = CircuitBreaker.of("azure-openai", CircuitBreakerConfig.custom()
                .slidingWindowSize(10)
                .minimumNumberOfCalls(5)
                .failureRateThreshold(50)
                .waitDurationInOpenState(Duration.ofSeconds(60))
                .permittedNumberOfCallsInHalfOpenState(2)
                .recordException(AzureOpenAiCircuitBreaker::isServiceFailure)
                .writableStackTraceEnabled(false)
                .build());
        breaker.getEventPublisher().onStateTransition(event ->
                log.warn("Azure OpenAI: circuit breaker {}", event.getStateTransition()));
        return breaker;
    }

    /** Timeouts, connection errors, too many requests and server errors. Every other error is an answer. */
    private static boolean isServiceFailure(Throwable error) {
        return error instanceof OpenAIIoException
                || error instanceof OpenAIServiceException answer
                && (answer.statusCode() == 429 || answer.statusCode() >= 500)
                || error instanceof OpenAIInvalidDataException && brokeOff(error);
    }

    /** The answer began and then stopped. Jackson's own exceptions mean that it arrived but is not readable. */
    private static boolean brokeOff(Throwable error) {
        Throwable cause = NestedExceptionUtils.getMostSpecificCause(error);
        return cause instanceof IOException && !(cause instanceof JsonProcessingException);
    }
}
