package com.fulfillops.inventory;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** Stock of one SKU in one warehouse. Physical stock equals available plus reserved. */
@Entity
@Table(name = "stock_levels")
public class StockLevel {

    @Id
    private UUID id;
    private String sku;
    private UUID warehouseId;
    private int available;
    private int reserved;
    private int reorderThreshold;
    private Instant updatedAt;

    protected StockLevel() {
    }

    public StockLevel(String sku, UUID warehouseId, int reorderThreshold) {
        this.id = UUID.randomUUID();
        this.sku = sku;
        this.warehouseId = warehouseId;
        this.reorderThreshold = reorderThreshold;
        this.updatedAt = Instant.now();
    }

    /** Applies both deltas or neither. */
    public void apply(int availableDelta, int reservedDelta) {
        int newAvailable = Math.addExact(available, availableDelta);
        int newReserved = Math.addExact(reserved, reservedDelta);
        if (newAvailable < 0 || newReserved < 0) {
            throw new InsufficientStockException(sku, available, reserved);
        }
        available = newAvailable;
        reserved = newReserved;
        updatedAt = Instant.now();
    }

    public void changeReorderThreshold(int newThreshold) {
        reorderThreshold = newThreshold;
        updatedAt = Instant.now();
    }

    public boolean isLow() {
        return available <= reorderThreshold;
    }

    public UUID getId() {
        return id;
    }

    public String getSku() {
        return sku;
    }

    public UUID getWarehouseId() {
        return warehouseId;
    }

    public int getAvailable() {
        return available;
    }

    public int getReserved() {
        return reserved;
    }

    public int getReorderThreshold() {
        return reorderThreshold;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
