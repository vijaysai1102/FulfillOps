package com.fulfillops.inventory;

import com.fulfillops.common.error.ApiException;
import com.fulfillops.common.web.PageResponse;
import com.fulfillops.inventory.InventoryDtos.AdjustmentRequest;
import com.fulfillops.inventory.InventoryDtos.InventorySummary;
import com.fulfillops.inventory.InventoryDtos.MovementResponse;
import com.fulfillops.inventory.InventoryDtos.ReservationResponse;
import com.fulfillops.inventory.InventoryDtos.SkuInventoryResponse;
import com.fulfillops.inventory.InventoryDtos.StockResponse;
import com.fulfillops.inventory.InventoryDtos.UpdateWarehouseRequest;
import com.fulfillops.inventory.InventoryDtos.WarehouseRequest;
import com.fulfillops.inventory.InventoryDtos.WarehouseResponse;
import com.fulfillops.inventory.InventoryDtos.WarehouseTotals;
import com.fulfillops.inventory.StockLedger.StockChange;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class InventoryService {

    private static final int DEFAULT_REORDER_THRESHOLD = 10;

    private final StockLevelRepository stockLevels;
    private final WarehouseRepository warehouses;
    private final ReservationRepository reservations;
    private final InventoryMovementRepository movements;
    private final StockLedger ledger;

    public InventoryService(StockLevelRepository stockLevels, WarehouseRepository warehouses,
                            ReservationRepository reservations, InventoryMovementRepository movements,
                            StockLedger ledger) {
        this.stockLevels = stockLevels;
        this.warehouses = warehouses;
        this.reservations = reservations;
        this.movements = movements;
        this.ledger = ledger;
    }

    @Transactional(readOnly = true)
    public PageResponse<StockResponse> searchStock(String search, UUID warehouseId, boolean lowStockOnly,
                                                   Pageable pageable) {
        Map<UUID, String> codes = warehouseCodes();
        return PageResponse.from(stockLevels.search(search.trim(), warehouseId, lowStockOnly, pageable),
                stock -> StockResponse.from(stock, codes));
    }

    @Transactional(readOnly = true)
    public SkuInventoryResponse findBySku(String sku) {
        String normalizedSku = sku.toUpperCase();
        List<StockLevel> found = stockLevels.findBySku(normalizedSku);
        if (found.isEmpty()) {
            throw ApiException.notFound("Inventory for SKU", normalizedSku);
        }
        Map<UUID, String> codes = warehouseCodes();
        return new SkuInventoryResponse(normalizedSku, found.stream().mapToInt(StockLevel::getAvailable).sum(),
                found.stream().mapToInt(StockLevel::getReserved).sum(),
                found.stream().map(stock -> StockResponse.from(stock, codes)).toList());
    }

    @Transactional
    public StockResponse adjust(AdjustmentRequest request, String actor) {
        if (request.quantityDelta() == 0) {
            throw ApiException.badRequest("ZERO_ADJUSTMENT", "The adjustment must change the quantity");
        }
        if (!warehouses.existsById(request.warehouseId())) {
            throw ApiException.badRequest("UNKNOWN_WAREHOUSE", "Warehouse " + request.warehouseId() + " does not exist");
        }
        String sku = request.sku().trim().toUpperCase();
        StockLevel stock = stockLevels.lockInWarehouse(List.of(sku), request.warehouseId()).stream().findFirst()
                .orElseGet(() -> stockLevels.saveAndFlush(
                        new StockLevel(sku, request.warehouseId(), DEFAULT_REORDER_THRESHOLD)));
        ledger.apply(stock, new StockChange(InventoryMovement.Type.ADJUSTMENT, request.quantityDelta(), 0, null,
                request.reason().trim(), actor));
        return StockResponse.from(stock, warehouseCodes());
    }

    @Transactional
    public StockResponse changeThreshold(UUID stockLevelId, int reorderThreshold) {
        StockLevel stock = stockLevels.lockById(stockLevelId)
                .orElseThrow(() -> ApiException.notFound("Stock level", stockLevelId));
        stock.changeReorderThreshold(reorderThreshold);
        return StockResponse.from(stock, warehouseCodes());
    }

    @Transactional(readOnly = true)
    public PageResponse<ReservationResponse> searchReservations(Reservation.Status status, Pageable pageable) {
        Map<UUID, String> codes = warehouseCodes();
        return PageResponse.from(reservations.search(status, pageable),
                reservation -> ReservationResponse.from(reservation, codes));
    }

    @Transactional(readOnly = true)
    public ReservationResponse findReservation(UUID reservationId) {
        return reservations.findById(reservationId)
                .map(reservation -> ReservationResponse.from(reservation, warehouseCodes()))
                .orElseThrow(() -> ApiException.notFound("Reservation", reservationId));
    }

    @Transactional(readOnly = true)
    public PageResponse<MovementResponse> searchMovements(String search, UUID warehouseId, InventoryMovement.Type type,
                                                          Pageable pageable) {
        Map<UUID, String> codes = warehouseCodes();
        return PageResponse.from(movements.search(search.trim(), warehouseId, type, pageable),
                movement -> MovementResponse.from(movement, codes));
    }

    @Transactional(readOnly = true)
    public List<WarehouseResponse> listWarehouses() {
        return warehouses.findAllByOrderByCode().stream().map(WarehouseResponse::from).toList();
    }

    @Transactional
    public WarehouseResponse createWarehouse(WarehouseRequest request) {
        String code = request.code().trim().toUpperCase();
        if (warehouses.existsByCode(code)) {
            throw ApiException.conflict("WAREHOUSE_CODE_IN_USE", "Warehouse " + code + " already exists");
        }
        return WarehouseResponse.from(warehouses.save(
                new Warehouse(code, request.name(), request.city(), request.region())));
    }

    @Transactional
    public WarehouseResponse updateWarehouse(UUID warehouseId, UpdateWarehouseRequest request) {
        Warehouse warehouse = warehouses.findById(warehouseId)
                .orElseThrow(() -> ApiException.notFound("Warehouse", warehouseId));
        warehouse.update(request.name(), request.city(), request.region(), request.active());
        return WarehouseResponse.from(warehouse);
    }

    @Transactional(readOnly = true)
    public InventorySummary summarize() {
        List<WarehouseTotals> totals = stockLevels.totalsByWarehouse();
        long activeReservations = reservations.countByStatus(Reservation.Status.HELD)
                + reservations.countByStatus(Reservation.Status.COMMITTED);
        return new InventorySummary(totals.stream().mapToLong(WarehouseTotals::available).sum(),
                totals.stream().mapToLong(WarehouseTotals::reserved).sum(),
                totals.stream().mapToLong(WarehouseTotals::lowStockItems).sum(), activeReservations, totals);
    }

    private Map<UUID, String> warehouseCodes() {
        return warehouses.findAll().stream().collect(Collectors.toMap(Warehouse::getId, Warehouse::getCode));
    }
}
