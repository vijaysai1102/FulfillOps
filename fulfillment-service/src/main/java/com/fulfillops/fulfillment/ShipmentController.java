package com.fulfillops.fulfillment;

import com.fulfillops.common.security.CurrentUser;
import com.fulfillops.common.web.PageRequests;
import com.fulfillops.common.web.PageResponse;
import com.fulfillops.fulfillment.FulfillmentDtos.FulfillmentReport;
import com.fulfillops.fulfillment.FulfillmentDtos.HistoryResponse;
import com.fulfillops.fulfillment.FulfillmentDtos.ShipmentDetailResponse;
import com.fulfillops.fulfillment.FulfillmentDtos.ShipmentResponse;
import com.fulfillops.fulfillment.FulfillmentDtos.UpdateShipmentRequest;
import jakarta.validation.Valid;
import java.util.Set;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
@PreAuthorize("hasAuthority('fulfillment:read')")
public class ShipmentController {

    private static final Set<String> SORTABLE = Set.of("createdAt", "updatedAt", "status");

    private final FulfillmentService fulfillmentService;

    public ShipmentController(FulfillmentService fulfillmentService) {
        this.fulfillmentService = fulfillmentService;
    }

    @GetMapping("/shipments")
    PageResponse<ShipmentResponse> search(JwtAuthenticationToken token,
                                          @RequestParam(defaultValue = "") String search,
                                          @RequestParam(required = false) ShipmentStatus status,
                                          @RequestParam(required = false) String warehouseCode,
                                          @RequestParam(defaultValue = "false") boolean assignedToMe,
                                          @RequestParam(defaultValue = "0") int page,
                                          @RequestParam(defaultValue = "20") int size,
                                          @RequestParam(defaultValue = "createdAt,desc") String sort) {
        return fulfillmentService.search(search, status, warehouseCode,
                assignedToMe ? CurrentUser.from(token).email() : null, PageRequests.of(page, size, sort, SORTABLE));
    }

    @GetMapping("/shipments/{id}")
    ShipmentDetailResponse find(@PathVariable UUID id) {
        return fulfillmentService.find(id);
    }

    /** Moving to SHIPPED may answer with FAILED when the simulated carrier refuses the address. */
    @PatchMapping("/shipments/{id}/status")
    @PreAuthorize("hasAuthority('fulfillment:write')")
    ShipmentDetailResponse changeStatus(JwtAuthenticationToken token, @PathVariable UUID id,
                                        @Valid @RequestBody UpdateShipmentRequest request) {
        fulfillmentService.changeStatus(id, request.status(), request.note(), CurrentUser.from(token).email());
        return fulfillmentService.find(id);
    }

    @PostMapping("/shipments/{id}/assign")
    @PreAuthorize("hasAuthority('fulfillment:write')")
    ShipmentDetailResponse assignToMe(JwtAuthenticationToken token, @PathVariable UUID id) {
        fulfillmentService.assign(id, CurrentUser.from(token).email());
        return fulfillmentService.find(id);
    }

    @GetMapping("/shipments/activity")
    PageResponse<HistoryResponse> activity(@RequestParam(defaultValue = "0") int page,
                                           @RequestParam(defaultValue = "20") int size) {
        return fulfillmentService.activity(PageRequests.of(page, size, "createdAt,desc", Set.of("createdAt")));
    }

    @GetMapping("/reports/fulfillment-summary")
    @PreAuthorize("hasAuthority('report:read')")
    FulfillmentReport summarize() {
        return fulfillmentService.summarize();
    }
}
