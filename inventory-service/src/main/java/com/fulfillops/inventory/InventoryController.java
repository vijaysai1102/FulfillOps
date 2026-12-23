package com.fulfillops.inventory;

import com.fulfillops.common.security.CurrentUser;
import com.fulfillops.common.web.PageRequests;
import com.fulfillops.common.web.PageResponse;
import com.fulfillops.inventory.InventoryDtos.AdjustmentRequest;
import com.fulfillops.inventory.InventoryDtos.InventorySummary;
import com.fulfillops.inventory.InventoryDtos.ManualReservationRequest;
import com.fulfillops.inventory.InventoryDtos.MovementResponse;
import com.fulfillops.inventory.InventoryDtos.ReservationLine;
import com.fulfillops.inventory.InventoryDtos.ReservationResponse;
import com.fulfillops.inventory.InventoryDtos.SkuInventoryResponse;
import com.fulfillops.inventory.InventoryDtos.StockResponse;
import com.fulfillops.inventory.InventoryDtos.ThresholdRequest;
import com.fulfillops.inventory.InventoryDtos.UpdateWarehouseRequest;
import com.fulfillops.inventory.InventoryDtos.WarehouseRequest;
import com.fulfillops.inventory.InventoryDtos.WarehouseResponse;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
@PreAuthorize("hasAuthority('inventory:read')")
public class InventoryController {

    private static final Set<String> STOCK_SORTABLE = Set.of("sku", "available", "reserved", "updatedAt");
    private static final Set<String> CREATED_SORTABLE = Set.of("createdAt");

    private final InventoryService inventoryService;
    private final ReservationService reservationService;

    public InventoryController(InventoryService inventoryService, ReservationService reservationService) {
        this.inventoryService = inventoryService;
        this.reservationService = reservationService;
    }

    @GetMapping("/inventory")
    PageResponse<StockResponse> searchStock(@RequestParam(defaultValue = "") String search,
                                            @RequestParam(required = false) UUID warehouseId,
                                            @RequestParam(defaultValue = "false") boolean lowStock,
                                            @RequestParam(defaultValue = "0") int page,
                                            @RequestParam(defaultValue = "20") int size,
                                            @RequestParam(defaultValue = "sku,asc") String sort) {
        return inventoryService.searchStock(search, warehouseId, lowStock,
                PageRequests.of(page, size, sort, STOCK_SORTABLE));
    }

    @GetMapping("/inventory/{sku}")
    SkuInventoryResponse findBySku(@PathVariable String sku) {
        return inventoryService.findBySku(sku);
    }

    @PostMapping("/inventory/adjustments")
    @PreAuthorize("hasAuthority('inventory:write')")
    StockResponse adjust(JwtAuthenticationToken token, @Valid @RequestBody AdjustmentRequest request) {
        return inventoryService.adjust(request, CurrentUser.from(token).email());
    }

    @PatchMapping("/inventory/stock-levels/{id}")
    @PreAuthorize("hasAuthority('inventory:write')")
    StockResponse changeThreshold(@PathVariable UUID id, @Valid @RequestBody ThresholdRequest request) {
        return inventoryService.changeThreshold(id, request.reorderThreshold());
    }

    @GetMapping("/inventory/reservations")
    PageResponse<ReservationResponse> searchReservations(@RequestParam(required = false) Reservation.Status status,
                                                         @RequestParam(defaultValue = "0") int page,
                                                         @RequestParam(defaultValue = "20") int size) {
        return inventoryService.searchReservations(status,
                PageRequests.of(page, size, "createdAt,desc", CREATED_SORTABLE));
    }

    /** Holds stock without an order. A rejected hold answers 409; repeating a reference returns the first result. */
    @PostMapping("/inventory/reservations")
    @PreAuthorize("hasAuthority('inventory:write')")
    ResponseEntity<ReservationResponse> reserve(JwtAuthenticationToken token,
                                                @Valid @RequestBody ManualReservationRequest request) {
        Map<String, Integer> quantitiesBySku = request.lines().stream().collect(Collectors.toMap(
                line -> line.sku().trim().toUpperCase(), ReservationLine::quantity, Math::addExact));
        Reservation reservation = reservationService.reserve(request.referenceId(), Reservation.Source.MANUAL,
                quantitiesBySku, CurrentUser.from(token).email());
        HttpStatus status = reservation.getStatus() == Reservation.Status.REJECTED
                ? HttpStatus.CONFLICT : HttpStatus.CREATED;
        return ResponseEntity.status(status).body(inventoryService.findReservation(reservation.getId()));
    }

    @PostMapping("/inventory/reservations/{id}/release")
    @PreAuthorize("hasAuthority('inventory:write')")
    ReservationResponse release(JwtAuthenticationToken token, @PathVariable UUID id) {
        reservationService.releaseManual(id, CurrentUser.from(token).email());
        return inventoryService.findReservation(id);
    }

    @GetMapping("/inventory/movements")
    PageResponse<MovementResponse> searchMovements(@RequestParam(defaultValue = "") String search,
                                                   @RequestParam(required = false) UUID warehouseId,
                                                   @RequestParam(required = false) InventoryMovement.Type type,
                                                   @RequestParam(defaultValue = "0") int page,
                                                   @RequestParam(defaultValue = "20") int size) {
        return inventoryService.searchMovements(search, warehouseId, type,
                PageRequests.of(page, size, "createdAt,desc", CREATED_SORTABLE));
    }

    @GetMapping("/warehouses")
    List<WarehouseResponse> listWarehouses() {
        return inventoryService.listWarehouses();
    }

    @PostMapping("/warehouses")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('inventory:write')")
    WarehouseResponse createWarehouse(@Valid @RequestBody WarehouseRequest request) {
        return inventoryService.createWarehouse(request);
    }

    @PutMapping("/warehouses/{id}")
    @PreAuthorize("hasAuthority('inventory:write')")
    WarehouseResponse updateWarehouse(@PathVariable UUID id, @Valid @RequestBody UpdateWarehouseRequest request) {
        return inventoryService.updateWarehouse(id, request);
    }

    @GetMapping("/reports/inventory-summary")
    @PreAuthorize("hasAuthority('report:read')")
    InventorySummary summarize() {
        return inventoryService.summarize();
    }
}
