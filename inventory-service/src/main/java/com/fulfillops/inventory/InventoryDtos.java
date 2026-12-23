package com.fulfillops.inventory;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class InventoryDtos {

    private static final int MAX_ADJUSTMENT = 1_000_000;

    private InventoryDtos() {
    }

    public record WarehouseRequest(
            @NotBlank @Pattern(regexp = "[A-Za-z0-9-]{2,20}", message = "must be 2 to 20 letters, digits or hyphens")
            String code,
            @NotBlank @Size(max = 120) String name, @NotBlank @Size(max = 80) String city,
            @NotBlank @Size(max = 80) String region) {
    }

    public record UpdateWarehouseRequest(@NotBlank @Size(max = 120) String name, @NotBlank @Size(max = 80) String city,
                                         @NotBlank @Size(max = 80) String region, @NotNull Boolean active) {
    }

    public record WarehouseResponse(UUID id, String code, String name, String city, String region, boolean active) {

        static WarehouseResponse from(Warehouse warehouse) {
            return new WarehouseResponse(warehouse.getId(), warehouse.getCode(), warehouse.getName(),
                    warehouse.getCity(), warehouse.getRegion(), warehouse.isActive());
        }
    }

    public record AdjustmentRequest(
            @NotBlank @Size(max = 40) String sku, @NotNull UUID warehouseId,
            @NotNull @Min(-MAX_ADJUSTMENT) @Max(MAX_ADJUSTMENT) Integer quantityDelta,
            @NotBlank @Size(max = 500) String reason) {
    }

    public record ThresholdRequest(@NotNull @PositiveOrZero Integer reorderThreshold) {
    }

    public record ManualReservationRequest(@NotNull UUID referenceId, @NotEmpty List<@Valid ReservationLine> lines) {
    }

    public record ReservationLine(@NotBlank String sku, @NotNull @Positive @Max(MAX_ADJUSTMENT) Integer quantity) {
    }

    public record StockResponse(UUID id, String sku, UUID warehouseId, String warehouseCode, int available,
                                int reserved, int onHand, int reorderThreshold, boolean lowStock, Instant updatedAt) {

        static StockResponse from(StockLevel stock, Map<UUID, String> warehouseCodes) {
            return new StockResponse(stock.getId(), stock.getSku(), stock.getWarehouseId(),
                    warehouseCodes.get(stock.getWarehouseId()), stock.getAvailable(), stock.getReserved(),
                    stock.getAvailable() + stock.getReserved(), stock.getReorderThreshold(), stock.isLow(),
                    stock.getUpdatedAt());
        }
    }

    public record SkuInventoryResponse(String sku, int available, int reserved, List<StockResponse> warehouses) {
    }

    public record ReservationResponse(UUID id, UUID referenceId, String source, String status, String warehouseCode,
                                      String reason, Instant expiresAt, Instant createdAt,
                                      List<ReservationLine> lines) {

        static ReservationResponse from(Reservation reservation, Map<UUID, String> warehouseCodes) {
            return new ReservationResponse(reservation.getId(), reservation.getReferenceId(),
                    reservation.getSource().name(), reservation.getStatus().name(),
                    warehouseCodes.get(reservation.getWarehouseId()), reservation.getReason(),
                    reservation.getExpiresAt(), reservation.getCreatedAt(),
                    reservation.getQuantitiesBySku().entrySet().stream()
                            .map(entry -> new ReservationLine(entry.getKey(), entry.getValue())).toList());
        }
    }

    public record MovementResponse(Long id, String sku, String warehouseCode, String type, int availableDelta,
                                   int reservedDelta, int availableAfter, int reservedAfter, UUID referenceId,
                                   String reason, String actor, Instant createdAt) {

        static MovementResponse from(InventoryMovement movement, Map<UUID, String> warehouseCodes) {
            return new MovementResponse(movement.getId(), movement.getSku(),
                    warehouseCodes.get(movement.getWarehouseId()), movement.getMovementType().name(),
                    movement.getAvailableDelta(), movement.getReservedDelta(), movement.getAvailableAfter(),
                    movement.getReservedAfter(), movement.getReferenceId(), movement.getReason(), movement.getActor(),
                    movement.getCreatedAt());
        }
    }

    public record WarehouseTotals(UUID warehouseId, String warehouseCode, String warehouseName, long available,
                                  long reserved, long lowStockItems) {
    }

    public record InventorySummary(long totalAvailable, long totalReserved, long lowStockItems,
                                   long activeReservations, List<WarehouseTotals> warehouses) {
    }
}
