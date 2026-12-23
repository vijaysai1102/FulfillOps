package com.fulfillops.fulfillment;

import com.fulfillops.fulfillment.FulfillmentEvents.OrderConfirmed;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.hibernate.annotations.BatchSize;

/** The work of preparing one order in one warehouse. Its progress is the status of the shipment. */
@Entity
@Table(name = "fulfillment_tasks")
public class FulfillmentTask {

    @Id
    private UUID id;
    private UUID orderId;
    private String orderNumber;
    private UUID warehouseId;
    private String warehouseCode;
    @Embedded
    private ShippingAddress shippingAddress;
    private String assignedTo;
    private Instant createdAt;

    @ElementCollection(fetch = FetchType.LAZY)
    @CollectionTable(name = "fulfillment_task_items", joinColumns = @JoinColumn(name = "task_id"))
    @BatchSize(size = 100)
    private List<TaskItem> items = new ArrayList<>();

    protected FulfillmentTask() {
    }

    public FulfillmentTask(OrderConfirmed order) {
        this.id = UUID.randomUUID();
        this.orderId = order.orderId();
        this.orderNumber = order.orderNumber();
        this.warehouseId = order.warehouseId();
        this.warehouseCode = order.warehouseCode();
        this.shippingAddress = order.shippingAddress();
        this.items.addAll(order.lines());
        this.createdAt = Instant.now();
    }

    public void assignTo(String operator) {
        assignedTo = operator;
    }

    public UUID getId() {
        return id;
    }

    public UUID getOrderId() {
        return orderId;
    }

    public String getOrderNumber() {
        return orderNumber;
    }

    public String getWarehouseCode() {
        return warehouseCode;
    }

    public ShippingAddress getShippingAddress() {
        return shippingAddress;
    }

    public String getAssignedTo() {
        return assignedTo;
    }

    public List<TaskItem> getItems() {
        return items;
    }
}
