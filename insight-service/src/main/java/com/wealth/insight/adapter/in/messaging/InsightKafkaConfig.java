package com.wealth.insight.adapter.in.messaging;

import com.wealth.market.events.PriceUpdatedEvent;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.kafka.autoconfigure.ConcurrentKafkaListenerContainerFactoryConfigurer;
import org.springframework.boot.kafka.autoconfigure.DefaultKafkaProducerFactoryCustomizer;
import org.springframework.boot.kafka.autoconfigure.KafkaProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.RedisSystemException;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaOperations;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.serializer.DelegatingByTypeSerializer;
import org.springframework.kafka.support.serializer.ErrorHandlingDeserializer;
import org.springframework.kafka.support.serializer.JacksonJsonDeserializer;
import org.springframework.kafka.support.serializer.JacksonJsonSerializer;
import org.springframework.util.backoff.ExponentialBackOff;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

@Configuration
class InsightKafkaConfig {

    private static final Logger log = LoggerFactory.getLogger(InsightKafkaConfig.class);

    /** Not {@code market-prices.DLT}: portfolio-service reads that one. */
    static final String DEAD_LETTER_TOPIC = "market-prices.insight.DLT";

    /**
     * Configures resilient Kafka consumer factory for PriceUpdatedEvent deserialization
     */
    @Bean
    ConsumerFactory<String, PriceUpdatedEvent> insightConsumerFactory(KafkaProperties kafkaProperties) {
        Map<String, Object> props = new HashMap<>(kafkaProperties.buildConsumerProperties());
        props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, ErrorHandlingDeserializer.class);
        props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, ErrorHandlingDeserializer.class);
        props.put(ErrorHandlingDeserializer.KEY_DESERIALIZER_CLASS, org.apache.kafka.common.serialization.StringDeserializer.class);
        props.put(ErrorHandlingDeserializer.VALUE_DESERIALIZER_CLASS, JacksonJsonDeserializer.class);
        props.put(JacksonJsonDeserializer.TRUSTED_PACKAGES, PriceUpdatedEvent.class.getPackageName());
        props.put(JacksonJsonDeserializer.VALUE_DEFAULT_TYPE, PriceUpdatedEvent.class.getName());
        return new DefaultKafkaConsumerFactory<>(props);
    }

    /** The number of copies is left to the broker, because it depends on the Kafka plan. */
    @Bean
    NewTopic insightDeadLetterTopic() {
        return TopicBuilder.name(DEAD_LETTER_TOPIC).partitions(1).build();
    }

    /**
     * This service only sends dead letters. An unreadable record arrives as byte[] and keeps its bytes. Every
     * other type is accepted too, because a record that cannot be sent would block its partition.
     */
    @Bean
    @SuppressWarnings("unchecked")
    DefaultKafkaProducerFactoryCustomizer deadLetterSerializer() {
        return factory -> ((DefaultKafkaProducerFactory<Object, Object>) factory).setValueSerializer(
                new DelegatingByTypeSerializer(Map.of(
                        byte[].class, new ByteArraySerializer(),
                        Object.class, new JacksonJsonSerializer<>()), true));
    }

    /**
     * An event that cannot be processed goes to {@link #DEAD_LETTER_TOPIC} after three more tries. A malformed
     * or unreadable one goes there at once. If Redis does not answer, the event is fine and waits for Redis.
     */
    @Bean
    DefaultErrorHandler insightErrorHandler(KafkaOperations<?, ?> kafkaTemplate) {
        // Partition -1: Kafka chooses, because the topic can have fewer partitions than the source.
        var deadLetters = new DeadLetterPublishingRecoverer(kafkaTemplate,
                (record, ex) -> new TopicPartition(DEAD_LETTER_TOPIC, -1));

        ExponentialBackOff threeTries = new ExponentialBackOff(1_000L, 2.0);
        threeTries.setMaxAttempts(3);
        ExponentialBackOff untilRedisAnswers = new ExponentialBackOff(1_000L, 2.0);
        untilRedisAnswers.setMaxInterval(30_000L);

        DefaultErrorHandler handler = new DefaultErrorHandler((record, ex) -> {
            deadLetters.accept(record, ex);
            log.error("[INSIGHT-DLQ] Sent the record {}-{}@{} to {}: {}", record.topic(), record.partition(),
                    record.offset(), DEAD_LETTER_TOPIC, NestedExceptionUtils.getMostSpecificCause(ex).toString());
        }, threeTries);
        handler.addNotRetryableExceptions(MalformedEventException.class);
        handler.setBackOffFunction((record, ex) -> isRedisOutage(ex) ? untilRedisAnswers : null);
        handler.setLogLevel(org.springframework.kafka.KafkaException.Level.WARN);
        return handler;
    }

    /**
     * Spring reports a broken connection as a general Redis error, with the I/O error as its cause.
     *
     * <p>shortcut: Spring Kafka asks again only when the class of the error changes. An event that met a broken
     * connection first keeps waiting if Redis then answers it with an error. Give the broken connection an
     * exception class of its own if that ever happens.
     */
    static boolean isRedisOutage(Exception ex) {
        return ex instanceof DataAccessResourceFailureException || ex instanceof QueryTimeoutException
                || ex instanceof RedisSystemException
                        && NestedExceptionUtils.getMostSpecificCause(ex) instanceof IOException;
    }

    @Bean
    @SuppressWarnings({"unchecked", "rawtypes"})
    ConcurrentKafkaListenerContainerFactory<String, PriceUpdatedEvent> kafkaListenerContainerFactory(
            ConcurrentKafkaListenerContainerFactoryConfigurer configurer,
            ConsumerFactory<String, PriceUpdatedEvent> insightConsumerFactory,
            DefaultErrorHandler insightErrorHandler
    ) {
        ConcurrentKafkaListenerContainerFactory factory = new ConcurrentKafkaListenerContainerFactory<>();
        configurer.configure(factory, (ConsumerFactory) insightConsumerFactory);
        factory.setCommonErrorHandler(insightErrorHandler);
        return factory;
    }
}
