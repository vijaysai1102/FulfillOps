package com.fulfillops.common.event;

import io.micrometer.core.instrument.MeterRegistry;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Moves committed outbox rows to Kafka.
 *
 * <p>A crash between the broker acknowledgement and the database commit re-sends the batch, so delivery is
 * at least once. Consumers remove duplicates by event ID.
 */
public class OutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);
    private static final int BATCH_SIZE = 200;
    private static final long SEND_TIMEOUT_SECONDS = 15;
    /** Only one relay per database may run; parallel relays could reorder events of the same aggregate. */
    private static final long RELAY_LOCK_ID = 7_301_001L;

    private final JdbcTemplate jdbcTemplate;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final TransactionTemplate transactionTemplate;
    private final MeterRegistry meterRegistry;

    public OutboxRelay(JdbcTemplate jdbcTemplate, KafkaTemplate<String, String> kafkaTemplate,
                       TransactionTemplate transactionTemplate, MeterRegistry meterRegistry) {
        this.jdbcTemplate = jdbcTemplate;
        this.kafkaTemplate = kafkaTemplate;
        this.transactionTemplate = transactionTemplate;
        this.meterRegistry = meterRegistry;
    }

    @Scheduled(fixedDelayString = "${fulfillops.outbox.poll-interval-ms:100}")
    public void relayPendingEvents() {
        try {
            Integer relayed;
            do {
                relayed = transactionTemplate.execute(status -> relayBatch());
            } while (relayed != null && relayed == BATCH_SIZE);
        } catch (RuntimeException exception) {
            meterRegistry.counter("fulfillops.outbox.failures").increment();
            log.warn("Outbox relay failed; the events stay pending and will be retried: {}", exception.getMessage());
        }
    }

    @Scheduled(fixedDelayString = "${fulfillops.outbox.cleanup-interval-ms:3600000}", initialDelay = 60_000)
    public void deletePublishedEvents() {
        jdbcTemplate.update("DELETE FROM outbox_events WHERE published_at < now() - interval '7 days'");
    }

    private int relayBatch() {
        Boolean lockAcquired = jdbcTemplate.queryForObject("SELECT pg_try_advisory_xact_lock(?)", Boolean.class,
                RELAY_LOCK_ID);
        if (!Boolean.TRUE.equals(lockAcquired)) {
            return 0;
        }
        List<PendingEvent> pendingEvents = jdbcTemplate.query("""
                SELECT sequence_number, topic, partition_key, envelope
                FROM outbox_events WHERE published_at IS NULL ORDER BY sequence_number LIMIT ?
                """, (row, index) -> new PendingEvent(row.getLong(1), row.getString(2), row.getString(3),
                row.getString(4)), BATCH_SIZE);
        if (pendingEvents.isEmpty()) {
            return 0;
        }
        awaitAcknowledgements(pendingEvents);
        jdbcTemplate.batchUpdate("UPDATE outbox_events SET published_at = now() WHERE sequence_number = ?",
                pendingEvents, BATCH_SIZE, (statement, event) -> statement.setLong(1, event.sequenceNumber()));
        meterRegistry.counter("fulfillops.outbox.published").increment(pendingEvents.size());
        return pendingEvents.size();
    }

    private void awaitAcknowledgements(List<PendingEvent> pendingEvents) {
        List<CompletableFuture<?>> sends = new ArrayList<>(pendingEvents.size());
        pendingEvents.forEach(event ->
                sends.add(kafkaTemplate.send(event.topic(), event.partitionKey(), event.envelope())));
        try {
            CompletableFuture.allOf(sends.toArray(CompletableFuture[]::new)).get(SEND_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while publishing outbox events", exception);
        } catch (Exception exception) {
            throw new IllegalStateException("Kafka did not acknowledge the outbox batch", exception);
        }
    }

    private record PendingEvent(long sequenceNumber, String topic, String partitionKey, String envelope) {
    }
}
