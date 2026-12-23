package com.fulfillops.common.event;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.List;
import java.util.stream.Stream;
import org.apache.kafka.common.TopicPartition;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.ExponentialBackOffWithMaxRetries;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "fulfillops.messaging.enabled", havingValue = "true")
public class MessagingConfiguration {

    private static final List<String> TOPICS = List.of(Topics.ORDER_CREATED, Topics.ORDER_CONFIRMED,
            Topics.ORDER_CANCELLATION, Topics.RESERVATION_COMMANDS, Topics.RELEASE_COMMANDS,
            Topics.RESERVATION_RESULTS, Topics.INVENTORY_ALERTS, Topics.FULFILLMENT_STATUS);
    private static final double BACKOFF_MULTIPLIER = 3.0;
    private static final long MAX_BACKOFF_MS = 10_000L;

    @Bean
    KafkaAdmin.NewTopics platformTopics(@Value("${fulfillops.messaging.partitions:3}") int partitions,
                                        @Value("${fulfillops.messaging.replicas:1}") int replicas) {
        return new KafkaAdmin.NewTopics(TOPICS.stream()
                .flatMap(topic -> Stream.of(topic, topic + Topics.DEAD_LETTER_SUFFIX))
                .map(topic -> TopicBuilder.name(topic).partitions(partitions).replicas(replicas).build())
                .toArray(org.apache.kafka.clients.admin.NewTopic[]::new));
    }

    @Bean
    TopicInitializer topicInitializer(KafkaAdmin kafkaAdmin) {
        return new TopicInitializer(kafkaAdmin);
    }

    @Bean
    EventPublisher eventPublisher(JdbcTemplate jdbcTemplate, ObjectMapper objectMapper) {
        return new EventPublisher(jdbcTemplate, objectMapper);
    }

    @Bean
    OutboxRelay outboxRelay(JdbcTemplate jdbcTemplate, KafkaTemplate<String, String> kafkaTemplate,
                            PlatformTransactionManager transactionManager, MeterRegistry meterRegistry) {
        Gauge.builder("fulfillops.outbox.pending", jdbcTemplate, MessagingConfiguration::countPendingEvents)
                .description("Events stored but not yet acknowledged by Kafka").register(meterRegistry);
        return new OutboxRelay(jdbcTemplate, kafkaTemplate, new TransactionTemplate(transactionManager), meterRegistry);
    }

    @Bean
    IdempotentEventProcessor idempotentEventProcessor(JdbcTemplate jdbcTemplate, ObjectMapper objectMapper,
                                                      PlatformTransactionManager transactionManager,
                                                      MeterRegistry meterRegistry) {
        return new IdempotentEventProcessor(jdbcTemplate, new TransactionTemplate(transactionManager), objectMapper,
                meterRegistry);
    }

    @Bean
    DefaultErrorHandler kafkaErrorHandler(KafkaTemplate<String, String> kafkaTemplate, MeterRegistry meterRegistry,
                                          @Value("${fulfillops.messaging.max-retries:4}") int maxRetries,
                                          @Value("${fulfillops.messaging.initial-backoff-ms:300}") long initialBackoff) {
        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(kafkaTemplate,
                (message, failure) -> {
                    meterRegistry.counter("fulfillops.events.dead_lettered", "topic", message.topic()).increment();
                    return new TopicPartition(message.topic() + Topics.DEAD_LETTER_SUFFIX, message.partition());
                });
        ExponentialBackOffWithMaxRetries backOff = new ExponentialBackOffWithMaxRetries(maxRetries);
        backOff.setInitialInterval(initialBackoff);
        backOff.setMultiplier(BACKOFF_MULTIPLIER);
        backOff.setMaxInterval(MAX_BACKOFF_MS);
        DefaultErrorHandler errorHandler = new DefaultErrorHandler(recoverer, backOff);
        errorHandler.addNotRetryableExceptions(InvalidEventException.class);
        return errorHandler;
    }

    private static double countPendingEvents(JdbcTemplate jdbcTemplate) {
        Long pending = jdbcTemplate.queryForObject("SELECT count(*) FROM outbox_events WHERE published_at IS NULL",
                Long.class);
        return pending == null ? 0 : pending;
    }
}
