package com.fulfillops.inventory;

import com.fulfillops.common.event.EventEnvelope;
import com.fulfillops.common.event.EventTypes;
import com.fulfillops.common.event.IdempotentEventProcessor;
import com.fulfillops.common.event.InvalidEventException;
import com.fulfillops.common.event.Topics;
import com.fulfillops.inventory.InventoryEvents.Line;
import com.fulfillops.inventory.InventoryEvents.OrderReference;
import com.fulfillops.inventory.InventoryEvents.ReleaseInventory;
import com.fulfillops.inventory.InventoryEvents.ReserveInventory;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
public class InventoryEventListener {

    private final IdempotentEventProcessor processor;
    private final ReservationService reservationService;

    public InventoryEventListener(IdempotentEventProcessor processor, ReservationService reservationService) {
        this.processor = processor;
        this.reservationService = reservationService;
    }

    @KafkaListener(topics = {Topics.RESERVATION_COMMANDS, Topics.RELEASE_COMMANDS, Topics.ORDER_CONFIRMED,
        Topics.FULFILLMENT_STATUS}, concurrency = "${fulfillops.messaging.concurrency:3}")
    void receive(String message) {
        processor.process(message, this::handle);
    }

    private void handle(EventEnvelope envelope) {
        switch (envelope.eventType()) {
            case EventTypes.RESERVE_INVENTORY -> reserve(processor.readPayload(envelope, ReserveInventory.class));
            case EventTypes.RELEASE_INVENTORY -> {
                ReleaseInventory command = processor.readPayload(envelope, ReleaseInventory.class);
                reservationService.releaseForOrder(command.orderId(), command.reason());
            }
            case EventTypes.ORDER_CONFIRMED -> reservationService.commit(orderId(envelope));
            case EventTypes.ORDER_SHIPPED -> reservationService.consume(orderId(envelope));
            default -> { /* Other fulfillment events do not affect stock. */ }
        }
    }

    private void reserve(ReserveInventory command) {
        if (command.lines() == null || command.lines().isEmpty()
                || command.lines().stream().anyMatch(line -> line.quantity() <= 0)) {
            throw new InvalidEventException("ReserveInventory needs at least one line with a positive quantity", null);
        }
        Map<String, Integer> quantitiesBySku = new TreeMap<>();
        for (Line line : command.lines()) {
            quantitiesBySku.merge(line.sku(), line.quantity(), Math::addExact);
        }
        reservationService.reserve(command.orderId(), Reservation.Source.ORDER, quantitiesBySku, "system");
    }

    private java.util.UUID orderId(EventEnvelope envelope) {
        return processor.readPayload(envelope, OrderReference.class).orderId();
    }
}
