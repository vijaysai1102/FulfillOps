package com.fulfillops.common.event;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fulfillops.common.web.CorrelationId;
import java.time.Instant;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Stores events in the outbox. Joins the caller's transaction so state and event commit together. */
public class EventPublisher {

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;

    public EventPublisher(JdbcTemplate jdbcTemplate, ObjectMapper objectMapper) {
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public UUID publish(String topic, String eventType, String aggregateId, Object payload) {
        EventEnvelope envelope = new EventEnvelope(UUID.randomUUID(), eventType, EventEnvelope.CURRENT_SCHEMA_VERSION,
                CorrelationId.currentOrGenerate(), aggregateId, Instant.now(), objectMapper.valueToTree(payload));
        jdbcTemplate.update("""
                INSERT INTO outbox_events (event_id, topic, partition_key, event_type, correlation_id, envelope)
                VALUES (?, ?, ?, ?, ?, ?)
                """, envelope.eventId(), topic, aggregateId, eventType, envelope.correlationId(), serialize(envelope));
        return envelope.eventId();
    }

    private String serialize(EventEnvelope envelope) {
        try {
            return objectMapper.writeValueAsString(envelope);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Event " + envelope.eventType() + " cannot be serialized", exception);
        }
    }
}
