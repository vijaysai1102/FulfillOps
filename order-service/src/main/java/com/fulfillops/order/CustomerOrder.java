package com.fulfillops.order;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.hibernate.annotations.BatchSize;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** Named CustomerOrder because ORDER is a reserved word in SQL and JPQL. */
@Entity
@Table(name = "orders")
public class CustomerOrder {

    @Id
    private UUID id;
    private String orderNumber;
    private UUID customerId;
    private String customerEmail;
    @Enumerated(EnumType.STRING)
    private OrderStatus status;
    @Enumerated(EnumType.STRING)
    private PaymentStatus paymentStatus;
    @JdbcTypeCode(SqlTypes.CHAR)
    private String currency;
    private BigDecimal totalAmount;
    @Embedded
    private ShippingAddress shippingAddress;
    private String warehouseCode;
    private String trackingReference;
    private String failureReason;
    private String correlationId;
    private Instant createdAt;
    private Instant updatedAt;
    @Version
    private Long version;

    @OneToMany(cascade = CascadeType.ALL, fetch = FetchType.LAZY)
    @JoinColumn(name = "order_id", nullable = false, updatable = false)
    @BatchSize(size = 100)
    private List<OrderItem> items = new ArrayList<>();

    protected CustomerOrder() {
    }

    public CustomerOrder(UUID id, String orderNumber, UUID customerId, String customerEmail, String currency,
                         ShippingAddress shippingAddress, List<OrderItem> items, String correlationId) {
        if (items.isEmpty()) {
            throw new IllegalArgumentException("An order needs at least one item");
        }
        this.id = id;
        this.orderNumber = orderNumber;
        this.customerId = customerId;
        this.customerEmail = customerEmail;
        this.currency = currency;
        this.shippingAddress = shippingAddress;
        this.items.addAll(items);
        this.totalAmount = items.stream().map(OrderItem::getLineTotal).reduce(BigDecimal.ZERO, BigDecimal::add);
        this.correlationId = correlationId;
        this.status = OrderStatus.PENDING;
        this.paymentStatus = PaymentStatus.PENDING;
        this.createdAt = Instant.now();
        this.updatedAt = createdAt;
    }

    public void moveTo(OrderStatus next) {
        if (!status.canMoveTo(next)) {
            throw new InvalidOrderTransitionException(orderNumber, status, next);
        }
        status = next;
        paymentStatus = switch (next) {
            case CONFIRMED -> PaymentStatus.AUTHORIZED;
            case CANCELLED, FAILED -> PaymentStatus.VOIDED;
            default -> paymentStatus;
        };
        updatedAt = Instant.now();
    }

    public void assignWarehouse(String code) {
        warehouseCode = code;
    }

    public void recordTracking(String reference) {
        trackingReference = reference;
    }

    public void recordFailure(String reason) {
        failureReason = reason;
    }

    public UUID getId() {
        return id;
    }

    public String getOrderNumber() {
        return orderNumber;
    }

    public UUID getCustomerId() {
        return customerId;
    }

    public String getCustomerEmail() {
        return customerEmail;
    }

    public OrderStatus getStatus() {
        return status;
    }

    public PaymentStatus getPaymentStatus() {
        return paymentStatus;
    }

    public String getCurrency() {
        return currency;
    }

    public BigDecimal getTotalAmount() {
        return totalAmount;
    }

    public ShippingAddress getShippingAddress() {
        return shippingAddress;
    }

    public String getWarehouseCode() {
        return warehouseCode;
    }

    public String getTrackingReference() {
        return trackingReference;
    }

    public String getFailureReason() {
        return failureReason;
    }

    public String getCorrelationId() {
        return correlationId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public List<OrderItem> getItems() {
        return items;
    }
}
