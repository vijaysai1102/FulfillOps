package com.fulfillops.fulfillment;

import com.fulfillops.common.event.EventEnvelope;
import com.fulfillops.common.event.EventTypes;
import com.fulfillops.common.event.IdempotentEventProcessor;
import com.fulfillops.common.event.InvalidEventException;
import com.fulfillops.common.event.Topics;
import com.fulfillops.fulfillment.FulfillmentEvents.CancellationRequested;
import com.fulfillops.fulfillment.FulfillmentEvents.OrderConfirmed;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
public class FulfillmentEventListener {

    private final IdempotentEventProcessor processor;
    private final FulfillmentService fulfillmentService;

    public FulfillmentEventListener(IdempotentEventProcessor processor, FulfillmentService fulfillmentService) {
        this.processor = processor;
        this.fulfillmentService = fulfillmentService;
    }

    @KafkaListener(topics = {Topics.ORDER_CONFIRMED, Topics.ORDER_CANCELLATION},
            concurrency = "${fulfillops.messaging.concurrency:3}")
    void receive(String message) {
        processor.process(message, this::handle);
    }

    private void handle(EventEnvelope envelope) {
        switch (envelope.eventType()) {
            case EventTypes.ORDER_CONFIRMED ->
                    fulfillmentService.createTask(processor.readPayload(envelope, OrderConfirmed.class));
            case EventTypes.ORDER_CANCELLATION_REQUESTED ->
                    fulfillmentService.cancelForOrder(processor.readPayload(envelope, CancellationRequested.class));
            default -> throw new InvalidEventException("Unknown event type " + envelope.eventType(), null);
        }
    }
}
