package com.fulfillops.inventory;

import com.fulfillops.common.error.ApiException;
import com.fulfillops.common.event.EventPublisher;
import com.fulfillops.common.event.EventTypes;
import com.fulfillops.common.event.InvalidEventException;
import com.fulfillops.common.event.Topics;
import com.fulfillops.inventory.InventoryEvents.InventoryReserved;
import com.fulfillops.inventory.InventoryEvents.InventoryUnavailable;
import com.fulfillops.inventory.InventoryEvents.Line;
import com.fulfillops.inventory.Reservation.Source;
import com.fulfillops.inventory.Reservation.Status;
import com.fulfillops.inventory.StockLedger.StockChange;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.persistence.EntityManager;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reserves, releases and consumes stock.
 *
 * <p>Concurrency strategy: an advisory lock on the reference serializes everything about one order, then row locks
 * on the stock levels, taken in ID order, serialize competing orders. Locks are always taken in that sequence.
 */
@Service
public class ReservationService {

    private static final Logger log = LoggerFactory.getLogger(ReservationService.class);
    private static final String SYSTEM_ACTOR = "system";

    private final ReservationRepository reservations;
    private final StockLevelRepository stockLevels;
    private final WarehouseRepository warehouses;
    private final StockLedger ledger;
    private final EventPublisher eventPublisher;
    private final JdbcTemplate jdbcTemplate;
    private final MeterRegistry meterRegistry;
    private final EntityManager entityManager;
    private final Duration reservationTtl;

    public ReservationService(ReservationRepository reservations, StockLevelRepository stockLevels,
                              WarehouseRepository warehouses, StockLedger ledger, EventPublisher eventPublisher,
                              JdbcTemplate jdbcTemplate, MeterRegistry meterRegistry,
                              EntityManager entityManager,
                              @Value("${fulfillops.reservations.ttl}") Duration reservationTtl) {
        this.reservations = reservations;
        this.stockLevels = stockLevels;
        this.warehouses = warehouses;
        this.ledger = ledger;
        this.eventPublisher = eventPublisher;
        this.jdbcTemplate = jdbcTemplate;
        this.meterRegistry = meterRegistry;
        this.entityManager = entityManager;
        this.reservationTtl = reservationTtl;
    }

    /** A repeated request returns the first outcome and does not touch stock again. */
    @Transactional
    public Reservation reserve(UUID referenceId, Source source, Map<String, Integer> quantitiesBySku, String actor) {
        lockReference(referenceId);
        Reservation reservation = reservations.findByReferenceId(referenceId)
                .orElseGet(() -> createReservation(referenceId, source, quantitiesBySku, actor));
        if (source == Source.ORDER) {
            publishOutcome(reservation);
        }
        return reservation;
    }

    @Transactional
    public void releaseForOrder(UUID orderId, String reason) {
        lockReference(orderId);
        Optional<Reservation> existing = reservations.findByReferenceId(orderId);
        if (existing.isEmpty()) {
            reservations.save(Reservation.releasedBeforeReservation(orderId, reason));
        } else if (existing.get().getStatus() == Status.CONSUMED) {
            throw new InvalidEventException("Order " + orderId + " has shipped; its stock cannot be released", null);
        } else if (existing.get().getStatus().holdsStock()) {
            returnStock(existing.get(), Status.RELEASED, reason, SYSTEM_ACTOR);
        }
        eventPublisher.publish(Topics.RESERVATION_RESULTS, EventTypes.INVENTORY_RELEASED, orderId.toString(),
                new InventoryUnavailable(orderId, reason));
    }

    @Transactional
    public Reservation releaseManual(UUID reservationId, String actor) {
        Reservation found = reservations.findById(reservationId)
                .orElseThrow(() -> ApiException.notFound("Reservation", reservationId));
        if (found.getSource() == Source.ORDER) {
            throw ApiException.conflict("ORDER_RESERVATION", "Cancel the order to release its stock");
        }
        lockReference(found.getReferenceId());
        // Another request may have finished while this one waited for the lock.
        Reservation current = refresh(found);
        if (!current.getStatus().holdsStock()) {
            throw ApiException.conflict("RESERVATION_CLOSED", "The reservation is already " + current.getStatus());
        }
        returnStock(current, Status.RELEASED, "Released manually", actor);
        return current;
    }

    @Transactional
    public void commit(UUID orderId) {
        lockReference(orderId);
        reservations.findByReferenceId(orderId).filter(found -> found.getStatus() == Status.HELD)
                .ifPresentOrElse(found -> found.moveTo(Status.COMMITTED, null),
                        () -> log.info("No held reservation to commit for order {}", orderId));
    }

    @Transactional
    public void consume(UUID orderId) {
        lockReference(orderId);
        Reservation reservation = reservations.findByReferenceId(orderId)
                .orElseThrow(() -> new IllegalStateException("No reservation exists for shipped order " + orderId));
        if (reservation.getStatus() == Status.CONSUMED) {
            return;
        }
        if (!reservation.getStatus().holdsStock()) {
            throw new InvalidEventException("Shipped order " + orderId + " holds no stock: "
                    + reservation.getStatus(), null);
        }
        lockStock(reservation).forEach(stock -> ledger.apply(stock, new StockChange(InventoryMovement.Type.SHIP, 0,
                -reservation.getQuantitiesBySku().get(stock.getSku()), orderId, "Order shipped", SYSTEM_ACTOR)));
        reservation.moveTo(Status.CONSUMED, null);
    }

    @Transactional
    public void expire(UUID referenceId) {
        lockReference(referenceId);
        reservations.findByReferenceId(referenceId)
                .filter(found -> found.getStatus() == Status.HELD && found.getExpiresAt().isBefore(Instant.now()))
                .ifPresent(this::expireHeld);
    }

    private void expireHeld(Reservation reservation) {
        String reason = "The reservation expired before the order was confirmed";
        returnStock(reservation, Status.EXPIRED, reason, SYSTEM_ACTOR);
        count("expired");
        if (reservation.getSource() == Source.ORDER) {
            eventPublisher.publish(Topics.RESERVATION_RESULTS, EventTypes.RESERVATION_EXPIRED,
                    reservation.getReferenceId().toString(),
                    new InventoryUnavailable(reservation.getReferenceId(), reason));
        }
    }

    private Reservation createReservation(UUID referenceId, Source source, Map<String, Integer> quantitiesBySku,
                                          String actor) {
        List<StockLevel> lockedStock = stockLevels.lockForReservation(quantitiesBySku.keySet());
        Optional<UUID> warehouseId = WarehouseSelector.select(lockedStock, quantitiesBySku);
        if (warehouseId.isEmpty()) {
            count("rejected");
            return reservations.save(Reservation.rejected(referenceId, source, quantitiesBySku,
                    WarehouseSelector.explainRejection(lockedStock, quantitiesBySku)));
        }
        lockedStock.stream().filter(stock -> stock.getWarehouseId().equals(warehouseId.get())).forEach(stock -> {
            int quantity = quantitiesBySku.get(stock.getSku());
            ledger.apply(stock, new StockChange(InventoryMovement.Type.RESERVE, -quantity, quantity, referenceId,
                    source == Source.ORDER ? "Reserved for order" : "Reserved manually", actor));
        });
        count("reserved");
        return reservations.save(Reservation.held(referenceId, source, quantitiesBySku, warehouseId.get(),
                Instant.now().plus(reservationTtl)));
    }

    private void returnStock(Reservation reservation, Status newStatus, String reason, String actor) {
        lockStock(reservation).forEach(stock -> {
            int quantity = reservation.getQuantitiesBySku().get(stock.getSku());
            ledger.apply(stock, new StockChange(InventoryMovement.Type.RELEASE, quantity, -quantity,
                    reservation.getReferenceId(), reason, actor));
        });
        reservation.moveTo(newStatus, reason);
    }

    private List<StockLevel> lockStock(Reservation reservation) {
        return stockLevels.lockInWarehouse(reservation.getQuantitiesBySku().keySet(), reservation.getWarehouseId());
    }

    private void publishOutcome(Reservation reservation) {
        UUID orderId = reservation.getReferenceId();
        if (reservation.getStatus().holdsStock() || reservation.getStatus() == Status.CONSUMED) {
            Warehouse warehouse = warehouses.findById(reservation.getWarehouseId()).orElseThrow();
            List<Line> lines = reservation.getQuantitiesBySku().entrySet().stream()
                    .map(entry -> new Line(entry.getKey(), entry.getValue())).toList();
            eventPublisher.publish(Topics.RESERVATION_RESULTS, EventTypes.INVENTORY_RESERVED, orderId.toString(),
                    new InventoryReserved(orderId, reservation.getId(), warehouse.getId(), warehouse.getCode(),
                            warehouse.getName(), lines));
        } else {
            eventPublisher.publish(Topics.RESERVATION_RESULTS, EventTypes.INVENTORY_REJECTED, orderId.toString(),
                    new InventoryUnavailable(orderId, reservation.getReason()));
        }
    }

    private Reservation refresh(Reservation reservation) {
        entityManager.refresh(reservation);
        return reservation;
    }

    private void lockReference(UUID referenceId) {
        jdbcTemplate.query("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))", row -> { }, referenceId.toString());
    }

    private void count(String outcome) {
        meterRegistry.counter("fulfillops.inventory.reservations", "outcome", outcome).increment();
    }
}
