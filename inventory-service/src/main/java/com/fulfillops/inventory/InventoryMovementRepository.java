package com.fulfillops.inventory;

import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface InventoryMovementRepository extends JpaRepository<InventoryMovement, Long> {

    @Query("SELECT m FROM InventoryMovement m WHERE m.sku LIKE concat('%', upper(:search), '%') "
            + "AND (:warehouseId IS NULL OR m.warehouseId = :warehouseId) "
            + "AND (:type IS NULL OR m.movementType = :type)")
    Page<InventoryMovement> search(String search, UUID warehouseId, InventoryMovement.Type type, Pageable pageable);
}
