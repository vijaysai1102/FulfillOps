# Architecture

## System

```mermaid
flowchart LR
  Browser --> Web[React dashboard<br/>nginx]
  Web -->|/api| Gateway[API gateway]
  Gateway --> Identity[identity-service]
  Gateway --> Catalog[catalog-service]
  Gateway --> Inventory[inventory-service]
  Gateway --> Order[order-service]
  Gateway --> Fulfillment[fulfillment-service]
  Order -->|prices, HTTP| Catalog
  Order <-->|events| Kafka[(Kafka)]
  Inventory <-->|events| Kafka
  Fulfillment <-->|events| Kafka
  Gateway -->|rate limits| Redis[(Redis)]
  Catalog -->|cache| Redis
  Identity --> IDB[(identity_db)]
  Catalog --> CDB[(catalog_db)]
  Inventory --> NDB[(inventory_db)]
  Order --> ODB[(order_db)]
  Fulfillment --> FDB[(fulfillment_db)]
```

Each service has its own database and its own login. No service can read the tables of another one.

## Successful order

```mermaid
sequenceDiagram
  actor C as Customer
  participant O as order-service
  participant P as catalog-service
  participant K as Kafka
  participant I as inventory-service
  participant F as fulfillment-service
  C->>O: POST /orders with Idempotency-Key
  O->>P: Read current prices
  O->>O: Save order, saga and outbox rows in one transaction
  O-->>C: 201 RESERVING_INVENTORY
  O->>K: ReserveInventory
  K->>I: ReserveInventory
  I->>I: Lock stock rows and hold the units
  I->>K: InventoryReserved
  K->>O: InventoryReserved
  O->>O: CONFIRMED, payment authorized (simulated)
  O->>K: OrderConfirmed
  K->>I: OrderConfirmed, hold no longer expires
  K->>F: OrderConfirmed, create task and shipment
  Note over F: Operator picks, packs, ships and delivers
  F->>K: FulfillmentStarted, OrderPacked, OrderShipped, OrderDelivered
  K->>O: Status follows
  K->>I: OrderShipped, reserved units leave stock
```

## Cancelled order and compensation

```mermaid
sequenceDiagram
  actor C as Customer
  participant O as order-service
  participant K as Kafka
  participant F as fulfillment-service
  participant I as inventory-service
  C->>O: POST /orders/{id}/cancel
  O->>O: CANCELLATION_PENDING
  O->>K: OrderCancellationRequested
  K->>F: OrderCancellationRequested
  alt Parcel still in the warehouse
    F->>K: FulfillmentCancelled
    K->>O: FulfillmentCancelled
    O->>K: ReleaseInventory
    K->>I: ReleaseInventory
    I->>I: Return reserved units to available stock
    I->>K: InventoryReleased
    K->>O: InventoryReleased
    O->>O: CANCELLED, payment voided
  else Parcel already left
    F->>K: CancellationRejected
    K->>O: CancellationRejected
    O->>O: Back to SHIPPED
  end
```

Fulfillment is asked first and stock is released second. The other way round, units could be sold again while an
operator is still packing them.

## Order states

```mermaid
stateDiagram-v2
  [*] --> PENDING
  PENDING --> RESERVING_INVENTORY
  RESERVING_INVENTORY --> CONFIRMED: InventoryReserved
  RESERVING_INVENTORY --> FAILED: rejected, expired or timed out
  RESERVING_INVENTORY --> CANCELLATION_PENDING: customer cancels
  CONFIRMED --> PROCESSING: picking starts
  CONFIRMED --> CANCELLATION_PENDING
  CONFIRMED --> FAILED: fulfillment failed
  PROCESSING --> SHIPPED
  PROCESSING --> CANCELLATION_PENDING
  PROCESSING --> FAILED: fulfillment failed
  SHIPPED --> DELIVERED
  CANCELLATION_PENDING --> CANCELLED: stock released
  CANCELLATION_PENDING --> SHIPPED: parcel already left
  DELIVERED --> [*]
  CANCELLED --> [*]
  FAILED --> [*]
```

The saga is a row in `saga_instances` with a step, a deadline and an attempt counter. A watchdog sends the command again
when a deadline passes. A reservation is given up after five attempts by default. Compensation is never given up,
because that would lose stock.

## Databases

```mermaid
erDiagram
  USERS ||--o{ USER_ROLES : has
  ROLES ||--o{ USER_ROLES : grants
  USERS ||--o{ REFRESH_TOKENS : owns
  CATEGORIES ||--o{ PRODUCTS : contains
  WAREHOUSES ||--o{ STOCK_LEVELS : holds
  WAREHOUSES ||--o{ INVENTORY_MOVEMENTS : records
  WAREHOUSES |o--o{ RESERVATIONS : serves
  RESERVATIONS ||--|{ RESERVATION_LINES : has
  ORDERS ||--|{ ORDER_ITEMS : has
  ORDERS ||--|{ ORDER_STATUS_HISTORY : records
  ORDERS ||--|| SAGA_INSTANCES : drives
  ORDERS ||--|| IDEMPOTENCY_RECORDS : created_by
  FULFILLMENT_TASKS ||--|{ FULFILLMENT_TASK_ITEMS : lists
  FULFILLMENT_TASKS ||--|| SHIPMENTS : becomes
  SHIPMENTS ||--|{ SHIPMENT_STATUS_HISTORY : records
  PRODUCTS { uuid id string sku decimal price string status }
  STOCK_LEVELS { string sku int available int reserved int reorder_threshold }
  RESERVATIONS { uuid reference_id string status timestamp expires_at }
  ORDERS { uuid id string order_number string status decimal total_amount }
  SAGA_INSTANCES { string step int attempts timestamp deadline }
  SHIPMENTS { uuid id string status string tracking_reference }
```

The groups belong to five databases: identity, catalog, inventory, order and fulfillment. There are no foreign keys
between them. Inventory, order and fulfillment also have `outbox_events` and `processed_events`.

## Decisions and trade-offs

| Decision | Benefit | Cost |
|---|---|---|
| Pessimistic row locks for stock | Popular SKUs do not cause retry storms. Locking in ID order prevents deadlocks | Reservations for one SKU run one after another |
| Transactional outbox | An event is published if and only if its business change was committed | Polling adds up to a fraction of a second of delay |
| One active relay per database | Keeps events of one order in sequence | A single publisher limits throughput per service |
| Orchestrated saga in order-service | The whole process is readable in one class | Order-service knows about the other steps |
| One warehouse per order | No partial shipments | An order can fail although the warehouses together have enough stock |
| JWT checked by every service | No central call for each request | A disabled user keeps access until the token expires, at most 15 minutes |
| Shared `platform-common` library | Outbox, consumer and security exist once | All services must be rebuilt when it changes |
