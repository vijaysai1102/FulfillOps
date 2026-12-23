# Event contracts, version 1

## Envelope

Every Kafka record has a JSON value with this structure. The record key is the `aggregateId`, so events for one order
stay in order within a topic.

```json
{
  "eventId": "0d0c3f0e-6a43-4f0c-9a0d-2f1f9f3a7b11",
  "eventType": "InventoryReserved",
  "schemaVersion": 1,
  "correlationId": "aa40804c-3e25-4fdc-a86a-c238a2408ecd",
  "aggregateId": "6f8f8c1c-5a0b-4a53-9f0e-0a7b1f6d2c55",
  "timestamp": "2026-12-23T00:44:08.512Z",
  "payload": { "orderId": "...", "reservationId": "...", "warehouseCode": "NJ-EDISON" }
}
```

`aggregateId` is the order ID, except in `LowStockDetected`, where it is the SKU.

## Topics

| Topic | Event types | Producer | Consumers |
|---|---|---|---|
| `fulfillops.order.created.v1` | `OrderCreated` | order | None yet. Published for future use such as notifications |
| `fulfillops.order.confirmed.v1` | `OrderConfirmed` | order | inventory, fulfillment |
| `fulfillops.order.cancellation.v1` | `OrderCancellationRequested` | order | fulfillment |
| `fulfillops.inventory.reservation-commands.v1` | `ReserveInventory` | order | inventory |
| `fulfillops.inventory.release-commands.v1` | `ReleaseInventory` | order | inventory |
| `fulfillops.inventory.reservation-results.v1` | `InventoryReserved`, `InventoryRejected`, `InventoryReleased`, `ReservationExpired` | inventory | order |
| `fulfillops.inventory.alerts.v1` | `LowStockDetected` | inventory | None yet. The dashboard reads low stock through the API |
| `fulfillops.fulfillment.status.v1` | `FulfillmentStarted`, `OrderPacked`, `OrderShipped`, `OrderDelivered`, `FulfillmentFailed`, `FulfillmentCancelled`, `CancellationRejected` | fulfillment | order, inventory |

A record that still fails after all retries goes to the topic with the suffix `.dlt`.

## Payloads

| Event | Fields |
|---|---|
| `OrderCreated` | `orderId`, `orderNumber`, `customerId`, `totalAmount`, `currency`, `lines[{sku, name, quantity}]` |
| `ReserveInventory` | `orderId`, `lines[{sku, name, quantity}]` |
| `ReleaseInventory`, `OrderCancellationRequested` | `orderId`, `reason` |
| `InventoryReserved` | `orderId`, `reservationId`, `warehouseId`, `warehouseCode`, `warehouseName`, `lines[{sku, quantity}]` |
| `InventoryRejected`, `InventoryReleased`, `ReservationExpired` | `orderId`, `reason` |
| `OrderConfirmed` | `orderId`, `orderNumber`, `warehouseId`, `warehouseCode`, `shippingAddress`, `lines[{sku, name, quantity}]` |
| All fulfillment events | `orderId`, `shipmentId`, `trackingReference`, `reason`. Empty fields are left out |
| `LowStockDetected` | `sku`, `warehouseId`, `available`, `reorderThreshold` |

## Rules for changes

- Adding an optional field keeps the version. Consumers ignore fields they do not know.
- Removing or renaming a field, or changing its meaning, needs a new topic with the suffix `.v2`. The producer writes
  to both topics until every consumer has moved.
- A consumer sends an envelope with an unknown `schemaVersion` to the dead-letter topic without retrying.

## Delivery guarantees

- **At least once.** The outbox relay may publish a record again after a crash.
- **Processed effectively once.** A consumer stores the `eventId` in `processed_events` in the same transaction as the
  business change, so a repeated record changes nothing. This is not exactly-once delivery.
- **Ordered per order within one topic**, not between topics. Consumers handle a release that arrives before its
  reservation, and a cancellation that arrives before the confirmation, by remembering it.
