package com.fulfillops.fulfillment;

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
@Table(name = "shipment_status_history")
public class ShipmentHistoryEntry {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private UUID shipmentId;
    @Enumerated(EnumType.STRING)
    private ShipmentStatus fromStatus;
    @Enumerated(EnumType.STRING)
    private ShipmentStatus toStatus;
    private String note;
    private String actor;
    private Instant createdAt;

    protected ShipmentHistoryEntry() {
    }

    public ShipmentHistoryEntry(UUID shipmentId, ShipmentStatus fromStatus, ShipmentStatus toStatus, String note,
                                String actor) {
        this.shipmentId = shipmentId;
        this.fromStatus = fromStatus;
        this.toStatus = toStatus;
        this.note = note;
        this.actor = actor;
        this.createdAt = Instant.now();
    }

    public UUID getShipmentId() {
        return shipmentId;
    }

    public ShipmentStatus getFromStatus() {
        return fromStatus;
    }

    public ShipmentStatus getToStatus() {
        return toStatus;
    }

    public String getNote() {
        return note;
    }

    public String getActor() {
        return actor;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
