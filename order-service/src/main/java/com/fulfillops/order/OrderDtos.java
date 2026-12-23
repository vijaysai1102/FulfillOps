package com.fulfillops.order;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class OrderDtos {

    private static final int MAX_QUANTITY = 10_000;

    private OrderDtos() {
    }

    public record CreateOrderRequest(@NotEmpty @Size(max = 50) List<@Valid OrderLineRequest> items,
                                     @NotNull @Valid ShippingAddress shippingAddress) {
    }

    public record OrderLineRequest(@NotNull UUID productId, @NotNull @Min(1) @Max(MAX_QUANTITY) Integer quantity) {
    }

    public record CancelOrderRequest(@Size(max = 300) String reason) {
    }

    public record OrderItemResponse(UUID productId, String sku, String name, BigDecimal unitPrice, int quantity,
                                    BigDecimal lineTotal) {
    }

    public record OrderSummaryResponse(UUID id, String orderNumber, String customerEmail, OrderStatus status,
                                       BigDecimal totalAmount, String currency, int itemCount, Instant createdAt) {

        static OrderSummaryResponse from(CustomerOrder order) {
            return new OrderSummaryResponse(order.getId(), order.getOrderNumber(), order.getCustomerEmail(),
                    order.getStatus(), order.getTotalAmount(), order.getCurrency(),
                    order.getItems().stream().mapToInt(OrderItem::getQuantity).sum(), order.getCreatedAt());
        }
    }

    public record OrderResponse(UUID id, String orderNumber, UUID customerId, String customerEmail, OrderStatus status,
                                PaymentStatus paymentStatus, String currency, BigDecimal totalAmount,
                                ShippingAddress shippingAddress, List<OrderItemResponse> items, String warehouseCode,
                                String trackingReference, String failureReason, boolean cancellable,
                                String correlationId, Instant createdAt, Instant updatedAt) {

        static OrderResponse from(CustomerOrder order) {
            return new OrderResponse(order.getId(), order.getOrderNumber(), order.getCustomerId(),
                    order.getCustomerEmail(), order.getStatus(), order.getPaymentStatus(), order.getCurrency(),
                    order.getTotalAmount(), order.getShippingAddress(),
                    order.getItems().stream().map(item -> new OrderItemResponse(item.getProductId(), item.getSku(),
                            item.getName(), item.getUnitPrice(), item.getQuantity(), item.getLineTotal())).toList(),
                    order.getWarehouseCode(), order.getTrackingReference(), order.getFailureReason(),
                    order.getStatus().isCancellable(), order.getCorrelationId(), order.getCreatedAt(),
                    order.getUpdatedAt());
        }
    }

    public record TimelineEntry(String eventType, OrderStatus fromStatus, OrderStatus toStatus, String detail,
                                String actor, Instant occurredAt) {

        static TimelineEntry from(OrderHistoryEntry entry) {
            return new TimelineEntry(entry.getEventType(), entry.getFromStatus(), entry.getToStatus(),
                    entry.getDetail(), entry.getActor(), entry.getCreatedAt());
        }
    }

    public record TimelineResponse(UUID orderId, String correlationId, String sagaStep, int sagaAttempts,
                                   String sagaLastError, List<TimelineEntry> entries) {
    }

    public record ActivityEntry(UUID orderId, String eventType, OrderStatus toStatus, String detail, String actor,
                                Instant occurredAt) {

        static ActivityEntry from(OrderHistoryEntry entry) {
            return new ActivityEntry(entry.getOrderId(), entry.getEventType(), entry.getToStatus(), entry.getDetail(),
                    entry.getActor(), entry.getCreatedAt());
        }
    }

    public record StatusCount(OrderStatus status, long count) {
    }

    public record TrendPoint(Instant bucket, long created, long completed, long unsuccessful) {
    }

    public record OrderReport(Instant from, Instant to, String bucketSize, long totalOrders, BigDecimal orderValue,
                              Double averageConfirmationSeconds, Double p95ConfirmationSeconds,
                              List<StatusCount> statusCounts, List<TrendPoint> trend) {
    }
}
