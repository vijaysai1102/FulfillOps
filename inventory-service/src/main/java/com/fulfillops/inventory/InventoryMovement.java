package com.fulfillops.inventory;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "inventory_movements")
public class InventoryMovement {

    public enum Type {
        ADJUSTMENT, RESERVE, RELEASE, SHIP
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String sku;
    private UUID warehouseId;
    @Enumerated(EnumType.STRING)
    private Type movementType;
    private int availableDelta;
    private int reservedDelta;
    private int availableAfter;
    private int reservedAfter;
    private UUID referenceId;
    private String reason;
    private String actor;
    private Instant createdAt;

    protected InventoryMovement() {
    }

    public InventoryMovement(StockLevel stock, Type type, int availableDelta, int reservedDelta, UUID referenceId,
                             String reason, String actor) {
        this.sku = stock.getSku();
        this.warehouseId = stock.getWarehouseId();
        this.movementType = type;
        this.availableDelta = availableDelta;
        this.reservedDelta = reservedDelta;
        this.availableAfter = stock.getAvailable();
        this.reservedAfter = stock.getReserved();
        this.referenceId = referenceId;
        this.reason = reason;
        this.actor = actor;
        this.createdAt = Instant.now();
    }

    public Long getId() {
        return id;
    }

    public String getSku() {
        return sku;
    }

    public UUID getWarehouseId() {
        return warehouseId;
    }

    public Type getMovementType() {
        return movementType;
    }

    public int getAvailableDelta() {
        return availableDelta;
    }

    public int getReservedDelta() {
        return reservedDelta;
    }

    public int getAvailableAfter() {
        return availableAfter;
    }

    public int getReservedAfter() {
        return reservedAfter;
    }

    public UUID getReferenceId() {
        return referenceId;
    }

    public String getReason() {
        return reason;
    }

    public String getActor() {
        return actor;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
