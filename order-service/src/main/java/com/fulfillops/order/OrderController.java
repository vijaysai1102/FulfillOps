package com.fulfillops.order;

import com.fulfillops.common.security.CurrentUser;
import com.fulfillops.common.web.PageRequests;
import com.fulfillops.common.web.PageResponse;
import com.fulfillops.order.OrderDtos.ActivityEntry;
import com.fulfillops.order.OrderDtos.CancelOrderRequest;
import com.fulfillops.order.OrderDtos.CreateOrderRequest;
import com.fulfillops.order.OrderDtos.OrderReport;
import com.fulfillops.order.OrderDtos.OrderResponse;
import com.fulfillops.order.OrderDtos.OrderSummaryResponse;
import com.fulfillops.order.OrderDtos.TimelineResponse;
import com.fulfillops.order.OrderService.CreationResult;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import java.net.URI;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class OrderController {

    private static final Set<String> ORDER_SORTABLE = Set.of("createdAt", "totalAmount", "orderNumber", "status");
    private static final int DEFAULT_REPORT_DAYS = 30;

    private final OrderService orderService;
    private final OrderReportService reportService;

    public OrderController(OrderService orderService, OrderReportService reportService) {
        this.orderService = orderService;
        this.reportService = reportService;
    }

    /** Answers 201 for a new order and 200 when the idempotency key was seen before. */
    @PostMapping("/orders")
    @PreAuthorize("hasAuthority('order:create')")
    ResponseEntity<OrderResponse> create(
            JwtAuthenticationToken token,
            @RequestHeader("Idempotency-Key")
            @Pattern(regexp = "[A-Za-z0-9_-]{8,100}") String idempotencyKey,
            @Valid @RequestBody CreateOrderRequest request) {
        CreationResult result = orderService.create(CurrentUser.from(token), token.getToken().getTokenValue(),
                idempotencyKey, request);
        return ResponseEntity.status(result.replayed() ? HttpStatus.OK : HttpStatus.CREATED)
                .location(URI.create("/api/v1/orders/" + result.order().id()))
                .header("Idempotent-Replayed", String.valueOf(result.replayed()))
                .body(result.order());
    }

    @GetMapping("/orders")
    PageResponse<OrderSummaryResponse> search(JwtAuthenticationToken token,
                                              @RequestParam(required = false) String search,
                                              @RequestParam(required = false) OrderStatus status,
                                              @RequestParam(required = false) Instant from,
                                              @RequestParam(required = false) Instant to,
                                              @RequestParam(defaultValue = "0") int page,
                                              @RequestParam(defaultValue = "20") int size,
                                              @RequestParam(defaultValue = "createdAt,desc") String sort) {
        return orderService.search(CurrentUser.from(token), search, status, from, to,
                PageRequests.of(page, size, sort, ORDER_SORTABLE));
    }

    @GetMapping("/orders/{id}")
    OrderResponse find(JwtAuthenticationToken token, @PathVariable UUID id) {
        return orderService.find(CurrentUser.from(token), id);
    }

    @GetMapping("/orders/{id}/timeline")
    TimelineResponse timeline(JwtAuthenticationToken token, @PathVariable UUID id) {
        return orderService.timeline(CurrentUser.from(token), id);
    }

    @PostMapping("/orders/{id}/cancel")
    OrderResponse cancel(JwtAuthenticationToken token, @PathVariable UUID id,
                         @Valid @RequestBody(required = false) CancelOrderRequest request) {
        return orderService.cancel(CurrentUser.from(token), id, request == null ? null : request.reason());
    }

    @GetMapping("/orders/activity")
    @PreAuthorize("hasAuthority('order:read-all')")
    PageResponse<ActivityEntry> activity(@RequestParam(defaultValue = "0") int page,
                                         @RequestParam(defaultValue = "20") int size) {
        return orderService.activity(PageRequests.of(page, size, "createdAt,desc", Set.of("createdAt")));
    }

    @GetMapping("/reports/order-summary")
    @PreAuthorize("hasAuthority('report:read')")
    OrderReport summarize(@RequestParam(required = false) Instant from, @RequestParam(required = false) Instant to) {
        Instant end = to == null ? Instant.now() : to;
        return reportService.summarize(from == null ? end.minus(DEFAULT_REPORT_DAYS, ChronoUnit.DAYS) : from, end);
    }
}
