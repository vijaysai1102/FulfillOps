export interface Page<T> {
  items: T[];
  page: number;
  size: number;
  totalItems: number;
  totalPages: number;
}

export type Permission =
  | "product:write" | "inventory:read" | "inventory:write" | "order:create" | "order:read-all" | "order:cancel-all"
  | "fulfillment:read" | "fulfillment:write" | "report:read" | "user:manage" | "system:read";

export interface User {
  id: string;
  email: string;
  fullName: string;
  enabled: boolean;
  roles: string[];
  permissions: Permission[];
  createdAt: string;
}

export interface Role { name: string; description: string; permissions: Permission[] }
export interface Session { accessToken: string; refreshToken: string; user: User }

export const PRODUCT_STATUSES = ["ACTIVE", "INACTIVE", "DISCONTINUED"] as const;
export type ProductStatus = (typeof PRODUCT_STATUSES)[number];
export interface Category { id: string; name: string; description: string }
export interface Product {
  id: string; sku: string; name: string; description: string; categoryId: string; categoryName: string;
  price: number; currency: string; status: ProductStatus; updatedAt: string; version: number;
}

export interface Warehouse { id: string; code: string; name: string; city: string; region: string; active: boolean }
export interface Stock {
  id: string; sku: string; warehouseId: string; warehouseCode: string; available: number; reserved: number;
  onHand: number; reorderThreshold: number; lowStock: boolean; updatedAt: string;
}
export const RESERVATION_STATUSES = ["HELD", "COMMITTED", "CONSUMED", "RELEASED", "EXPIRED", "REJECTED"] as const;
export interface Reservation {
  id: string; referenceId: string; source: "ORDER" | "MANUAL"; status: (typeof RESERVATION_STATUSES)[number];
  warehouseCode?: string; reason?: string; expiresAt?: string; createdAt: string;
  lines: { sku: string; quantity: number }[];
}
export const MOVEMENT_TYPES = ["ADJUSTMENT", "RESERVE", "RELEASE", "SHIP"] as const;
export interface Movement {
  id: number; sku: string; warehouseCode: string; type: (typeof MOVEMENT_TYPES)[number]; availableDelta: number;
  reservedDelta: number; availableAfter: number; reservedAfter: number; referenceId?: string; reason: string;
  actor: string; createdAt: string;
}

export const ORDER_STATUSES = [
  "PENDING", "RESERVING_INVENTORY", "CONFIRMED", "PROCESSING", "SHIPPED", "DELIVERED", "CANCELLATION_PENDING",
  "CANCELLED", "FAILED",
] as const;
export type OrderStatus = (typeof ORDER_STATUSES)[number];
export interface OrderSummary {
  id: string; orderNumber: string; customerEmail: string; status: OrderStatus; totalAmount: number; currency: string;
  itemCount: number; createdAt: string;
}
export interface ShippingAddress {
  recipient: string; addressLine: string; city: string; region: string; postalCode: string; country: string;
}
export interface Order {
  id: string; orderNumber: string; customerId: string; customerEmail: string; status: OrderStatus;
  paymentStatus: "PENDING" | "AUTHORIZED" | "VOIDED"; currency: string; totalAmount: number;
  shippingAddress: ShippingAddress;
  items: { productId: string; sku: string; name: string; unitPrice: number; quantity: number; lineTotal: number }[];
  warehouseCode?: string; trackingReference?: string; failureReason?: string; cancellable: boolean;
  correlationId: string; createdAt: string; updatedAt: string;
}
export interface Timeline {
  orderId: string; correlationId: string; sagaStep: string; sagaAttempts: number; sagaLastError?: string;
  entries: {
    eventType: string; fromStatus?: OrderStatus; toStatus: OrderStatus; detail?: string; actor: string;
    occurredAt: string;
  }[];
}

export const SHIPMENT_STATUSES = [
  "PENDING", "PICKING", "PACKED", "SHIPPED", "DELIVERED", "FAILED", "CANCELLED",
] as const;
export type ShipmentStatus = (typeof SHIPMENT_STATUSES)[number];
export interface Shipment {
  id: string; orderId: string; orderNumber: string; warehouseCode: string; assignedTo?: string;
  status: ShipmentStatus; carrier?: string; trackingReference?: string; failureReason?: string;
  shippingAddress: ShippingAddress; items: { sku: string; name: string; quantity: number }[];
  shippedAt?: string; deliveredAt?: string; createdAt: string; updatedAt: string;
}
export interface ShipmentHistory {
  shipmentId: string; fromStatus?: ShipmentStatus; toStatus: ShipmentStatus; note?: string; actor: string;
  occurredAt: string;
}
export interface ShipmentDetail { shipment: Shipment; history: ShipmentHistory[] }

export interface OrderReport {
  from: string; to: string; bucketSize: "hour" | "day"; totalOrders: number; orderValue: number;
  averageConfirmationSeconds?: number; p95ConfirmationSeconds?: number;
  statusCounts: { status: OrderStatus; count: number }[];
  trend: { bucket: string; created: number; completed: number; unsuccessful: number }[];
}
export interface InventoryReport {
  totalAvailable: number; totalReserved: number; lowStockItems: number; activeReservations: number;
  warehouses: {
    warehouseId: string; warehouseCode: string; warehouseName: string; available: number; reserved: number;
    lowStockItems: number;
  }[];
}
export interface FulfillmentReport {
  totalShipments: number; openShipments: number; averageHoursToShip?: number;
  statusCounts: { status: ShipmentStatus; count: number }[];
  warehouses: { warehouseCode: string; open: number; total: number }[];
}
export interface ServiceHealth { service: string; status: string; responseTimeMs: number }
export interface OrderActivity {
  orderId: string; eventType: string; toStatus: OrderStatus; detail?: string; actor: string; occurredAt: string;
}
