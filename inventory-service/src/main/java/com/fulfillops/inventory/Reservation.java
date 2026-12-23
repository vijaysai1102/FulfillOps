package com.fulfillops.inventory;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapKeyColumn;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import org.hibernate.annotations.BatchSize;

@Entity
@Table(name = "reservations")
public class Reservation {

    /** HELD can expire. COMMITTED belongs to a confirmed order. CONSUMED has left the warehouse. */
    public enum Status {
        HELD, COMMITTED, CONSUMED, RELEASED, EXPIRED, REJECTED;

        public boolean holdsStock() {
            return this == HELD || this == COMMITTED;
        }
    }

    public enum Source {
        ORDER, MANUAL
    }

    @Id
    private UUID id;
    private UUID referenceId;
    @Enumerated(EnumType.STRING)
    private Source source;
    @Enumerated(EnumType.STRING)
    private Status status;
    private UUID warehouseId;
    private String reason;
    private Instant expiresAt;
    private Instant createdAt;
    private Instant updatedAt;

    @ElementCollection(fetch = FetchType.LAZY)
    @CollectionTable(name = "reservation_lines", joinColumns = @JoinColumn(name = "reservation_id"))
    @MapKeyColumn(name = "sku")
    @Column(name = "quantity")
    @BatchSize(size = 100)
    private Map<String, Integer> quantitiesBySku = new TreeMap<>();

    protected Reservation() {
    }

    private Reservation(UUID referenceId, Source source, Status status, Map<String, Integer> quantitiesBySku) {
        this.id = UUID.randomUUID();
        this.referenceId = referenceId;
        this.source = source;
        this.status = status;
        this.quantitiesBySku.putAll(quantitiesBySku);
        this.createdAt = Instant.now();
        this.updatedAt = createdAt;
    }

    public static Reservation held(UUID referenceId, Source source, Map<String, Integer> quantitiesBySku,
                                   UUID warehouseId, Instant expiresAt) {
        Reservation reservation = new Reservation(referenceId, source, Status.HELD, quantitiesBySku);
        reservation.warehouseId = warehouseId;
        reservation.expiresAt = expiresAt;
        return reservation;
    }

    public static Reservation rejected(UUID referenceId, Source source, Map<String, Integer> quantitiesBySku,
                                       String reason) {
        Reservation reservation = new Reservation(referenceId, source, Status.REJECTED, quantitiesBySku);
        reservation.reason = reason;
        return reservation;
    }

    /** Records a release that overtook its reservation, so the late reservation is refused. */
    public static Reservation releasedBeforeReservation(UUID referenceId, String reason) {
        Reservation reservation = new Reservation(referenceId, Source.ORDER, Status.RELEASED, Map.of());
        reservation.reason = reason;
        return reservation;
    }

    public void moveTo(Status newStatus, String newReason) {
        status = newStatus;
        reason = newReason;
        expiresAt = null;
        updatedAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public UUID getReferenceId() {
        return referenceId;
    }

    public Source getSource() {
        return source;
    }

    public Status getStatus() {
        return status;
    }

    public UUID getWarehouseId() {
        return warehouseId;
    }

    public String getReason() {
        return reason;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Map<String, Integer> getQuantitiesBySku() {
        return quantitiesBySku;
    }
}
