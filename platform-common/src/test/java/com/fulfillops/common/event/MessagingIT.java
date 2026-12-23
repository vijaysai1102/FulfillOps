package com.fulfillops.common.event;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import com.fulfillops.common.test.MessagingIntegrationTest;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest(classes = MessagingIT.TestApplication.class, properties = {
        "spring.config.import=classpath:platform-defaults.yml",
        "spring.application.name=messaging-test",
        "fulfillops.messaging.enabled=true",
        "spring.flyway.enabled=false",
        "spring.sql.init.mode=always",
        "spring.sql.init.schema-locations=classpath:test-messaging-schema.sql"})
class MessagingIT extends MessagingIntegrationTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(20);

    @Autowired
    private EventPublisher publisher;
    @Autowired
    private TransactionTemplate transactionTemplate;
    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private RecordingListener listener;

    @BeforeEach
    void clearRecordings() {
        listener.handled.clear();
        listener.deadLetters.clear();
        listener.failuresRemaining = 0;
    }

    @Test
    void publishesCommittedEventsInOrder() {
        String aggregateId = UUID.randomUUID().toString();
        IntStream.range(0, 20).forEach(index -> publish(aggregateId, index));

        await().atMost(TIMEOUT).until(() -> listener.handled.size() == 20);
        assertThat(listener.handled).extracting(event -> event.payload().get("index").asInt())
                .containsExactlyElementsOf(IntStream.range(0, 20).boxed().toList());
    }

    @Test
    void discardsEventWhenBusinessTransactionRollsBack() {
        String aggregateId = UUID.randomUUID().toString();
        transactionTemplate.executeWithoutResult(status -> {
            publisher.publish(Topics.ORDER_CREATED, "Test", aggregateId, Map.of("index", 1));
            status.setRollbackOnly();
        });

        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM outbox_events WHERE partition_key = ?",
                Integer.class, aggregateId)).isZero();
    }

    @Test
    void refusesToPublishOutsideTransaction() {
        assertThatThrownBy(() -> publisher.publish(Topics.ORDER_CREATED, "Test", "id", Map.of()))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    @Test
    void handlesRedeliveredEventOnce() {
        String aggregateId = UUID.randomUUID().toString();
        publish(aggregateId, 1);
        await().atMost(TIMEOUT).until(() -> listener.handled.size() == 1);
        String envelope = jdbcTemplate.queryForObject("SELECT envelope FROM outbox_events WHERE partition_key = ?",
                String.class, aggregateId);

        kafkaTemplate.send(Topics.ORDER_CREATED, aggregateId, envelope).join();
        publish(aggregateId, 2);

        await().atMost(TIMEOUT).until(() -> listener.handled.size() >= 2);
        assertThat(listener.handled).extracting(event -> event.payload().get("index").asInt()).containsExactly(1, 2);
    }

    @Test
    void retriesTransientFailure() {
        listener.failuresRemaining = 2;
        publish(UUID.randomUUID().toString(), 7);

        await().atMost(TIMEOUT).until(() -> listener.handled.size() == 1);
        assertThat(listener.deadLetters).isEmpty();
    }

    @Test
    void deadLettersEventAfterRetriesAreExhausted() {
        listener.failuresRemaining = Integer.MAX_VALUE;
        publish(UUID.randomUUID().toString(), 8);

        await().atMost(TIMEOUT).until(() -> listener.deadLetters.size() == 1);
        assertThat(listener.handled).isEmpty();
    }

    @Test
    void deadLettersMalformedAndUnsupportedMessagesWithoutBlockingThePartition() {
        kafkaTemplate.send(Topics.ORDER_CREATED, 0, "bad", "{not json").join();
        kafkaTemplate.send(Topics.ORDER_CREATED, 0, "bad", """
                {"eventId":"%s","eventType":"T","schemaVersion":99,"correlationId":"c","aggregateId":"a",
                 "timestamp":"2026-01-01T00:00:00Z","payload":{}}""".formatted(UUID.randomUUID())).join();

        await().atMost(TIMEOUT).until(() -> listener.deadLetters.size() == 2);
    }

    private void publish(String aggregateId, int index) {
        transactionTemplate.executeWithoutResult(status ->
                publisher.publish(Topics.ORDER_CREATED, "Test", aggregateId, Map.of("index", index)));
    }

    @EnableAutoConfiguration
    @Import(RecordingListener.class)
    static class TestApplication {
    }

    static class RecordingListener {

        private final List<EventEnvelope> handled = new CopyOnWriteArrayList<>();
        private final List<String> deadLetters = new CopyOnWriteArrayList<>();
        private volatile int failuresRemaining;
        private final IdempotentEventProcessor processor;

        RecordingListener(IdempotentEventProcessor processor) {
            this.processor = processor;
        }

        @KafkaListener(topics = Topics.ORDER_CREATED)
        void receive(String message) {
            processor.process(message, envelope -> {
                if (failuresRemaining > 0) {
                    failuresRemaining--;
                    throw new IllegalStateException("simulated failure");
                }
                handled.add(envelope);
            });
        }

        @KafkaListener(topics = Topics.ORDER_CREATED + Topics.DEAD_LETTER_SUFFIX, groupId = "dead-letter-test")
        void receiveDeadLetter(String message) {
            deadLetters.add(message);
        }
    }
}
