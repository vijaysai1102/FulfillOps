package com.fulfillops.inventory;

import java.util.List;
import java.util.UUID;

/** Payloads this service reads and writes. Field meaning is documented in docs/event-contracts.md. */
public final class InventoryEvents {

    private InventoryEvents() {
    }

    public record Line(String sku, int quantity) {
    }

    public record ReserveInventory(UUID orderId, List<Line> lines) {
    }

    public record ReleaseInventory(UUID orderId, String reason) {
    }

    public record OrderReference(UUID orderId) {
    }

    public record InventoryReserved(UUID orderId, UUID reservationId, UUID warehouseId, String warehouseCode,
                                    String warehouseName, List<Line> lines) {
    }

    public record InventoryUnavailable(UUID orderId, String reason) {
    }

    public record LowStockDetected(String sku, UUID warehouseId, int available, int reorderThreshold) {
    }
}
