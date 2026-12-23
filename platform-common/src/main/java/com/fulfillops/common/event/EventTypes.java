package com.fulfillops.common.event;

public final class EventTypes {

    public static final String ORDER_CREATED = "OrderCreated";
    public static final String ORDER_CONFIRMED = "OrderConfirmed";
    public static final String ORDER_CANCELLATION_REQUESTED = "OrderCancellationRequested";
    public static final String RESERVE_INVENTORY = "ReserveInventory";
    public static final String RELEASE_INVENTORY = "ReleaseInventory";
    public static final String INVENTORY_RESERVED = "InventoryReserved";
    public static final String INVENTORY_REJECTED = "InventoryRejected";
    public static final String INVENTORY_RELEASED = "InventoryReleased";
    public static final String RESERVATION_EXPIRED = "ReservationExpired";
    public static final String LOW_STOCK_DETECTED = "LowStockDetected";
    public static final String FULFILLMENT_STARTED = "FulfillmentStarted";
    public static final String ORDER_PACKED = "OrderPacked";
    public static final String ORDER_SHIPPED = "OrderShipped";
    public static final String ORDER_DELIVERED = "OrderDelivered";
    public static final String FULFILLMENT_FAILED = "FulfillmentFailed";
    public static final String FULFILLMENT_CANCELLED = "FulfillmentCancelled";
    public static final String CANCELLATION_REJECTED = "CancellationRejected";

    private EventTypes() {
    }
}
