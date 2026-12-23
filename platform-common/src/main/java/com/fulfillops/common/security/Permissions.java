package com.fulfillops.common.security;

/** Permission names carried in the access token's {@code permissions} claim. */
public final class Permissions {

    public static final String PRODUCT_WRITE = "product:write";
    public static final String INVENTORY_READ = "inventory:read";
    public static final String INVENTORY_WRITE = "inventory:write";
    public static final String ORDER_CREATE = "order:create";
    public static final String ORDER_READ_ALL = "order:read-all";
    public static final String ORDER_CANCEL_ALL = "order:cancel-all";
    public static final String FULFILLMENT_READ = "fulfillment:read";
    public static final String FULFILLMENT_WRITE = "fulfillment:write";
    public static final String REPORT_READ = "report:read";
    public static final String USER_MANAGE = "user:manage";
    public static final String SYSTEM_READ = "system:read";

    private Permissions() {
    }
}
