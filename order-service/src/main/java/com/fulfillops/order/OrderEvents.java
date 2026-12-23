package com.fulfillops.order;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/** Payloads this service reads and writes. Field meaning is documented in docs/event-contracts.md. */
public final class OrderEvents {

    private OrderEvents() {
    }

    public record Line(String sku, String name, int quantity) {
    }

    public record OrderCreated(UUID orderId, String orderNumber, UUID customerId, BigDecimal totalAmount,
                               String currency, List<Line> lines) {
    }

    public record ReserveInventory(UUID orderId, List<Line> lines) {
    }

    public record OrderReason(UUID orderId, String reason) {
    }

    public record OrderConfirmed(UUID orderId, String orderNumber, UUID warehouseId, String warehouseCode,
                                 ShippingAddress shippingAddress, List<Line> lines) {
    }

    public record InventoryReserved(UUID orderId, UUID warehouseId, String warehouseCode) {
    }

    public record FulfillmentUpdate(UUID orderId, String trackingReference, String reason) {
    }
}
