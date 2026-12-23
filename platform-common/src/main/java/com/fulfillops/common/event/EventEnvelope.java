package com.fulfillops.common.event;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.util.UUID;

/** Wire format of every FulfillOps event. See docs/event-contracts.md. */
public record EventEnvelope(
        UUID eventId,
        String eventType,
        int schemaVersion,
        String correlationId,
        String aggregateId,
        Instant timestamp,
        JsonNode payload) {

    public static final int CURRENT_SCHEMA_VERSION = 1;
}
