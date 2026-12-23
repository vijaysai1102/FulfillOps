package com.fulfillops.fulfillment;

import java.util.List;
import java.util.UUID;

/** Payloads this service reads and writes. Field meaning is documented in docs/event-contracts.md. */
public final class FulfillmentEvents {

    private FulfillmentEvents() {
    }

    public record OrderConfirmed(UUID orderId, String orderNumber, UUID warehouseId, String warehouseCode,
                                 ShippingAddress shippingAddress, List<TaskItem> lines) {
    }

    public record CancellationRequested(UUID orderId, String reason) {
    }

    public record FulfillmentUpdate(UUID orderId, UUID shipmentId, String trackingReference, String reason) {
    }
}
