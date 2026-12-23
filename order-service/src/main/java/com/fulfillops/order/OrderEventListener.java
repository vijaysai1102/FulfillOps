package com.fulfillops.order;

import com.fulfillops.common.event.EventEnvelope;
import com.fulfillops.common.event.EventTypes;
import com.fulfillops.common.event.IdempotentEventProcessor;
import com.fulfillops.common.event.InvalidEventException;
import com.fulfillops.common.event.Topics;
import com.fulfillops.order.OrderEvents.FulfillmentUpdate;
import com.fulfillops.order.OrderEvents.InventoryReserved;
import com.fulfillops.order.OrderEvents.OrderReason;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
public class OrderEventListener {

    private final IdempotentEventProcessor processor;
    private final OrderSaga saga;

    public OrderEventListener(IdempotentEventProcessor processor, OrderSaga saga) {
        this.processor = processor;
        this.saga = saga;
    }

    @KafkaListener(topics = {Topics.RESERVATION_RESULTS, Topics.FULFILLMENT_STATUS},
            concurrency = "${fulfillops.messaging.concurrency:3}")
    void receive(String message) {
        processor.process(message, this::handle);
    }

    private void handle(EventEnvelope envelope) {
        switch (envelope.eventType()) {
            case EventTypes.INVENTORY_RESERVED ->
                    saga.inventoryReserved(processor.readPayload(envelope, InventoryReserved.class));
            case EventTypes.INVENTORY_REJECTED -> saga.inventoryRejected(reason(envelope));
            case EventTypes.RESERVATION_EXPIRED -> saga.reservationExpired(reason(envelope));
            case EventTypes.INVENTORY_RELEASED -> saga.inventoryReleased(reason(envelope));
            case EventTypes.FULFILLMENT_STARTED -> saga.fulfillmentStarted(update(envelope));
            case EventTypes.ORDER_PACKED -> saga.orderPacked(update(envelope));
            case EventTypes.ORDER_SHIPPED -> saga.orderShipped(update(envelope));
            case EventTypes.ORDER_DELIVERED -> saga.orderDelivered(update(envelope));
            case EventTypes.FULFILLMENT_FAILED -> saga.fulfillmentFailed(update(envelope));
            case EventTypes.FULFILLMENT_CANCELLED -> saga.fulfillmentCancelled(update(envelope));
            // OrderShipped precedes this event on the same partition and already corrected the order.
            case EventTypes.CANCELLATION_REJECTED -> { }
            default -> throw new InvalidEventException("Unknown event type " + envelope.eventType(), null);
        }
    }

    private OrderReason reason(EventEnvelope envelope) {
        return processor.readPayload(envelope, OrderReason.class);
    }

    private FulfillmentUpdate update(EventEnvelope envelope) {
        return processor.readPayload(envelope, FulfillmentUpdate.class);
    }
}
