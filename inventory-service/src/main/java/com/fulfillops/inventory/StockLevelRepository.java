package com.fulfillops.inventory;

import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface StockLevelRepository extends JpaRepository<StockLevel, UUID> {

    /** Locks in ID order. A fixed order means two orders with the same SKUs cannot deadlock. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM StockLevel s WHERE s.sku IN :skus "
            + "AND s.warehouseId IN (SELECT w.id FROM Warehouse w WHERE w.active = true) ORDER BY s.id")
    List<StockLevel> lockForReservation(Collection<String> skus);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM StockLevel s WHERE s.sku IN :skus AND s.warehouseId = :warehouseId ORDER BY s.id")
    List<StockLevel> lockInWarehouse(Collection<String> skus, UUID warehouseId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM StockLevel s WHERE s.id = :id")
    Optional<StockLevel> lockById(UUID id);

    List<StockLevel> findBySku(String sku);

    @Query("SELECT s FROM StockLevel s WHERE s.sku LIKE concat('%', upper(:search), '%') "
            + "AND (:warehouseId IS NULL OR s.warehouseId = :warehouseId) "
            + "AND (:lowStockOnly = false OR s.available <= s.reorderThreshold)")
    Page<StockLevel> search(String search, UUID warehouseId, boolean lowStockOnly, Pageable pageable);

    @Query("SELECT new com.fulfillops.inventory.InventoryDtos$WarehouseTotals(w.id, w.code, w.name, "
            + "coalesce(sum(s.available), 0), coalesce(sum(s.reserved), 0), "
            + "coalesce(sum(CASE WHEN s.available <= s.reorderThreshold THEN 1 ELSE 0 END), 0)) "
            + "FROM Warehouse w LEFT JOIN StockLevel s ON s.warehouseId = w.id "
            + "GROUP BY w.id, w.code, w.name ORDER BY w.code")
    List<InventoryDtos.WarehouseTotals> totalsByWarehouse();
}
