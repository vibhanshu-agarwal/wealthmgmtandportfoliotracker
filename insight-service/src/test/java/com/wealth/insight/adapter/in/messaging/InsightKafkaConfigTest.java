package com.wealth.insight.adapter.in.messaging;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;

import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.lettuce.LettuceExceptionConverter;

import io.lettuce.core.RedisCommandExecutionException;
import io.lettuce.core.RedisCommandTimeoutException;
import io.lettuce.core.RedisConnectionException;
import io.lettuce.core.RedisException;

/** Only an outage of Redis lets an event wait. Every other error ends in the dead-letter topic. */
class InsightKafkaConfigTest {

    private final LettuceExceptionConverter asSpringReportsIt = new LettuceExceptionConverter();

    @Test
    void aRedisThatDoesNotAnswerIsAnOutage() {
        assertThat(isRedisOutage(new RedisConnectionException("Unable to connect"))).isTrue();
        assertThat(isRedisOutage(new RedisCommandTimeoutException())).isTrue();
    }

    /** Until it is connected again, Lettuce answers every command with the error that broke the connection. */
    @Test
    void aBrokenConnectionIsAnOutage() {
        assertThat(isRedisOutage(new RedisException(new IOException("Connection reset by peer")))).isTrue();
    }

    @Test
    void anErrorThatRedisAnswersIsNoOutage() {
        assertThat(isRedisOutage(new RedisCommandExecutionException("WRONGTYPE"))).isFalse();
    }

    @Test
    void anIoErrorOutsideRedisIsNoOutage() {
        assertThat(InsightKafkaConfig.isRedisOutage(new RuntimeException(new IOException("disk full")))).isFalse();
    }

    private boolean isRedisOutage(RedisException ex) {
        return InsightKafkaConfig.isRedisOutage(asSpringReportsIt.convert(ex));
    }
}
