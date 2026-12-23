package com.fulfillops.fulfillment;

import com.fulfillops.common.error.ApiException;
import com.fulfillops.fulfillment.ShippingProvider.CarrierBooking;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "shipments")
public class Shipment {

    @Id
    private UUID id;
    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "task_id")
    private FulfillmentTask task;
    @Enumerated(EnumType.STRING)
    private ShipmentStatus status;
    private String carrier;
    private String trackingReference;
    private String failureReason;
    private Instant shippedAt;
    private Instant deliveredAt;
    private Instant createdAt;
    private Instant updatedAt;
    @Version
    private Long version;

    protected Shipment() {
    }

    public Shipment(FulfillmentTask task) {
        this.id = UUID.randomUUID();
        this.task = task;
        this.status = ShipmentStatus.PENDING;
        this.createdAt = Instant.now();
        this.updatedAt = createdAt;
    }

    public void moveTo(ShipmentStatus next) {
        if (!status.canMoveTo(next)) {
            throw ApiException.conflict("INVALID_SHIPMENT_TRANSITION",
                    "A shipment cannot move from " + status + " to " + next);
        }
        status = next;
        updatedAt = Instant.now();
        if (next == ShipmentStatus.DELIVERED) {
            deliveredAt = updatedAt;
        }
    }

    public void ship(CarrierBooking booking) {
        moveTo(ShipmentStatus.SHIPPED);
        carrier = booking.carrier();
        trackingReference = booking.trackingReference();
        shippedAt = updatedAt;
    }

    public void fail(String reason) {
        moveTo(ShipmentStatus.FAILED);
        failureReason = reason;
    }

    public UUID getId() {
        return id;
    }

    public FulfillmentTask getTask() {
        return task;
    }

    public ShipmentStatus getStatus() {
        return status;
    }

    public String getCarrier() {
        return carrier;
    }

    public String getTrackingReference() {
        return trackingReference;
    }

    public String getFailureReason() {
        return failureReason;
    }

    public Instant getShippedAt() {
        return shippedAt;
    }

    public Instant getDeliveredAt() {
        return deliveredAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
