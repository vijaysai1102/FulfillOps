package com.fulfillops.order;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

public enum OrderStatus {
    PENDING,
    RESERVING_INVENTORY,
    CONFIRMED,
    PROCESSING,
    SHIPPED,
    DELIVERED,
    CANCELLATION_PENDING,
    CANCELLED,
    FAILED;

    private static final Map<OrderStatus, Set<OrderStatus>> ALLOWED_TRANSITIONS = Map.of(
            PENDING, EnumSet.of(RESERVING_INVENTORY),
            RESERVING_INVENTORY, EnumSet.of(CONFIRMED, FAILED, CANCELLATION_PENDING),
            CONFIRMED, EnumSet.of(PROCESSING, FAILED, CANCELLATION_PENDING),
            PROCESSING, EnumSet.of(SHIPPED, FAILED, CANCELLATION_PENDING),
            SHIPPED, EnumSet.of(DELIVERED),
            // A parcel may leave the warehouse while the cancellation is still on its way.
            CANCELLATION_PENDING, EnumSet.of(CANCELLED, SHIPPED),
            DELIVERED, EnumSet.noneOf(OrderStatus.class),
            CANCELLED, EnumSet.noneOf(OrderStatus.class),
            FAILED, EnumSet.noneOf(OrderStatus.class));

    public boolean canMoveTo(OrderStatus next) {
        return ALLOWED_TRANSITIONS.get(this).contains(next);
    }

    public boolean isCancellable() {
        return canMoveTo(CANCELLATION_PENDING);
    }
}
