package com.fulfillops.common.event;

/** Topic names. The suffix is the major contract version: incompatible changes get a new topic. */
public final class Topics {

    public static final String ORDER_CREATED = "fulfillops.order.created.v1";
    public static final String ORDER_CONFIRMED = "fulfillops.order.confirmed.v1";
    public static final String ORDER_CANCELLATION = "fulfillops.order.cancellation.v1";
    public static final String RESERVATION_COMMANDS = "fulfillops.inventory.reservation-commands.v1";
    public static final String RELEASE_COMMANDS = "fulfillops.inventory.release-commands.v1";
    public static final String RESERVATION_RESULTS = "fulfillops.inventory.reservation-results.v1";
    public static final String INVENTORY_ALERTS = "fulfillops.inventory.alerts.v1";
    public static final String FULFILLMENT_STATUS = "fulfillops.fulfillment.status.v1";
    public static final String DEAD_LETTER_SUFFIX = ".dlt";

    private Topics() {
    }
}
