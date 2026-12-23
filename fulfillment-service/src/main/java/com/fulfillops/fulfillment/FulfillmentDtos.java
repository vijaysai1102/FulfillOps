package com.fulfillops.fulfillment;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class FulfillmentDtos {

    private FulfillmentDtos() {
    }

    public record UpdateShipmentRequest(@NotNull ShipmentStatus status, @Size(max = 300) String note) {
    }

    public record ShipmentResponse(UUID id, UUID orderId, String orderNumber, String warehouseCode, String assignedTo,
                                   ShipmentStatus status, String carrier, String trackingReference,
                                   String failureReason, ShippingAddress shippingAddress, List<TaskItem> items,
                                   Instant shippedAt, Instant deliveredAt, Instant createdAt, Instant updatedAt) {

        static ShipmentResponse from(Shipment shipment) {
            FulfillmentTask task = shipment.getTask();
            return new ShipmentResponse(shipment.getId(), task.getOrderId(), task.getOrderNumber(),
                    task.getWarehouseCode(), task.getAssignedTo(), shipment.getStatus(), shipment.getCarrier(),
                    shipment.getTrackingReference(), shipment.getFailureReason(), task.getShippingAddress(),
                    List.copyOf(task.getItems()), shipment.getShippedAt(), shipment.getDeliveredAt(),
                    shipment.getCreatedAt(), shipment.getUpdatedAt());
        }
    }

    public record HistoryResponse(UUID shipmentId, ShipmentStatus fromStatus, ShipmentStatus toStatus, String note,
                                  String actor, Instant occurredAt) {

        static HistoryResponse from(ShipmentHistoryEntry entry) {
            return new HistoryResponse(entry.getShipmentId(), entry.getFromStatus(), entry.getToStatus(),
                    entry.getNote(), entry.getActor(), entry.getCreatedAt());
        }
    }

    public record ShipmentDetailResponse(ShipmentResponse shipment, List<HistoryResponse> history) {
    }

    public record StatusCount(ShipmentStatus status, long count) {
    }

    public record WarehouseCount(String warehouseCode, long open, long total) {
    }

    public record FulfillmentReport(long totalShipments, long openShipments, Double averageHoursToShip,
                                    List<StatusCount> statusCounts, List<WarehouseCount> warehouses) {
    }
}
