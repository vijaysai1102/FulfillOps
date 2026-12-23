package com.fulfillops.fulfillment;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface ShipmentRepository extends JpaRepository<Shipment, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM Shipment s WHERE s.id = :id")
    Optional<Shipment> lockById(UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM Shipment s WHERE s.task.orderId = :orderId")
    Optional<Shipment> lockByOrderId(UUID orderId);

    @EntityGraph(attributePaths = "task")
    @Query("SELECT s FROM Shipment s WHERE (:status IS NULL OR s.status = :status) "
            + "AND (:warehouseCode IS NULL OR s.task.warehouseCode = :warehouseCode) "
            + "AND (:assignedTo IS NULL OR s.task.assignedTo = :assignedTo) "
            + "AND (s.task.orderNumber LIKE concat('%', upper(:search), '%') "
            + "OR s.trackingReference LIKE concat('%', upper(:search), '%'))")
    Page<Shipment> search(String search, ShipmentStatus status, String warehouseCode, String assignedTo,
                          Pageable pageable);
}
