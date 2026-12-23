package com.fulfillops.fulfillment;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

public enum ShipmentStatus {
    PENDING,
    PICKING,
    PACKED,
    SHIPPED,
    DELIVERED,
    FAILED,
    CANCELLED;

    private static final Map<ShipmentStatus, Set<ShipmentStatus>> ALLOWED_TRANSITIONS = Map.of(
            PENDING, EnumSet.of(PICKING, FAILED, CANCELLED),
            PICKING, EnumSet.of(PACKED, FAILED, CANCELLED),
            PACKED, EnumSet.of(SHIPPED, FAILED, CANCELLED),
            SHIPPED, EnumSet.of(DELIVERED),
            DELIVERED, EnumSet.noneOf(ShipmentStatus.class),
            FAILED, EnumSet.noneOf(ShipmentStatus.class),
            CANCELLED, EnumSet.noneOf(ShipmentStatus.class));

    public boolean canMoveTo(ShipmentStatus next) {
        return ALLOWED_TRANSITIONS.get(this).contains(next);
    }

    public boolean hasLeftWarehouse() {
        return this == SHIPPED || this == DELIVERED;
    }
}
