package com.fulfillops.common.event;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fulfillops.common.web.CorrelationId;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.time.Instant;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/** Runs a handler once per event ID by recording the ID in the handler's own transaction. */
public class IdempotentEventProcessor {

    private static final Logger log = LoggerFactory.getLogger(IdempotentEventProcessor.class);

    private final JdbcTemplate jdbcTemplate;
    private final TransactionTemplate transactionTemplate;
    private final ObjectMapper objectMapper;
    private final MeterRegistry meterRegistry;

    public IdempotentEventProcessor(JdbcTemplate jdbcTemplate, TransactionTemplate transactionTemplate,
                                    ObjectMapper objectMapper, MeterRegistry meterRegistry) {
        this.jdbcTemplate = jdbcTemplate;
        this.transactionTemplate = transactionTemplate;
        this.objectMapper = objectMapper;
        this.meterRegistry = meterRegistry;
    }

    public void process(String message, Consumer<EventEnvelope> handler) {
        EventEnvelope envelope = parse(message);
        MDC.put(CorrelationId.MDC_KEY, envelope.correlationId());
        try {
            boolean handled = Boolean.TRUE.equals(transactionTemplate.execute(status -> {
                if (!markProcessed(envelope)) {
                    return false;
                }
                handler.accept(envelope);
                return true;
            }));
            record(envelope, handled ? "processed" : "duplicate");
            log.info("Event {} {} for aggregate {}: {}", envelope.eventType(), envelope.eventId(),
                    envelope.aggregateId(), handled ? "processed" : "skipped as duplicate");
        } catch (RuntimeException exception) {
            record(envelope, "failed");
            throw exception;
        } finally {
            MDC.remove(CorrelationId.MDC_KEY);
        }
    }

    public <T> T readPayload(EventEnvelope envelope, Class<T> payloadType) {
        try {
            return objectMapper.treeToValue(envelope.payload(), payloadType);
        } catch (JsonProcessingException exception) {
            throw new InvalidEventException("Payload of " + envelope.eventType() + " is invalid", exception);
        }
    }

    private boolean markProcessed(EventEnvelope envelope) {
        return jdbcTemplate.update("""
                INSERT INTO processed_events (event_id, event_type, aggregate_id) VALUES (?, ?, ?)
                ON CONFLICT (event_id) DO NOTHING
                """, envelope.eventId(), envelope.eventType(), envelope.aggregateId()) == 1;
    }

    private EventEnvelope parse(String message) {
        try {
            EventEnvelope envelope = objectMapper.readValue(message, EventEnvelope.class);
            if (envelope.eventId() == null || envelope.eventType() == null || envelope.aggregateId() == null
                    || envelope.timestamp() == null || envelope.payload() == null) {
                throw new InvalidEventException("The event envelope is missing required fields", null);
            }
            if (envelope.schemaVersion() != EventEnvelope.CURRENT_SCHEMA_VERSION) {
                throw new InvalidEventException("Unsupported schema version " + envelope.schemaVersion(), null);
            }
            return envelope;
        } catch (JsonProcessingException exception) {
            throw new InvalidEventException("The event envelope is not valid JSON", exception);
        }
    }

    private void record(EventEnvelope envelope, String outcome) {
        meterRegistry.counter("fulfillops.events.consumed", "type", envelope.eventType(), "outcome", outcome)
                .increment();
        Duration delay = Duration.between(envelope.timestamp(), Instant.now());
        meterRegistry.timer("fulfillops.events.delay", "type", envelope.eventType())
                .record(delay.isNegative() ? Duration.ZERO : delay);
    }
}
