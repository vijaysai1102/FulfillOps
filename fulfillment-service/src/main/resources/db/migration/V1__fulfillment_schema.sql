CREATE TABLE fulfillment_tasks (
    id             UUID PRIMARY KEY,
    order_id       UUID         NOT NULL UNIQUE,
    order_number   VARCHAR(30)  NOT NULL,
    warehouse_id   UUID         NOT NULL,
    warehouse_code VARCHAR(20)  NOT NULL,
    recipient      VARCHAR(120) NOT NULL,
    address_line   VARCHAR(200) NOT NULL,
    city           VARCHAR(80)  NOT NULL,
    region         VARCHAR(80)  NOT NULL,
    postal_code    VARCHAR(20)  NOT NULL,
    country        CHAR(2)      NOT NULL,
    assigned_to    VARCHAR(254),
    created_at     TIMESTAMPTZ  NOT NULL
);
CREATE INDEX idx_tasks_warehouse ON fulfillment_tasks (warehouse_code);
CREATE INDEX idx_tasks_assigned ON fulfillment_tasks (assigned_to);

CREATE TABLE fulfillment_task_items (
    task_id  UUID         NOT NULL REFERENCES fulfillment_tasks (id) ON DELETE CASCADE,
    sku      VARCHAR(40)  NOT NULL,
    name     VARCHAR(160) NOT NULL,
    quantity INTEGER      NOT NULL CHECK (quantity > 0),
    PRIMARY KEY (task_id, sku)
);

CREATE TABLE shipments (
    id                 UUID PRIMARY KEY,
    task_id            UUID        NOT NULL UNIQUE REFERENCES fulfillment_tasks (id) ON DELETE CASCADE,
    status             VARCHAR(12) NOT NULL
        CHECK (status IN ('PENDING', 'PICKING', 'PACKED', 'SHIPPED', 'DELIVERED', 'FAILED', 'CANCELLED')),
    carrier            VARCHAR(60),
    tracking_reference VARCHAR(40) UNIQUE,
    failure_reason     VARCHAR(500),
    shipped_at         TIMESTAMPTZ,
    delivered_at       TIMESTAMPTZ,
    created_at         TIMESTAMPTZ NOT NULL,
    updated_at         TIMESTAMPTZ NOT NULL,
    version            BIGINT      NOT NULL DEFAULT 0
);
CREATE INDEX idx_shipments_status_created ON shipments (status, created_at DESC);

CREATE TABLE shipment_status_history (
    id          BIGSERIAL PRIMARY KEY,
    shipment_id UUID         NOT NULL REFERENCES shipments (id) ON DELETE CASCADE,
    from_status VARCHAR(12),
    to_status   VARCHAR(12)  NOT NULL,
    note        VARCHAR(500),
    actor       VARCHAR(254) NOT NULL,
    created_at  TIMESTAMPTZ  NOT NULL
);
CREATE INDEX idx_shipment_history_shipment ON shipment_status_history (shipment_id, id);
CREATE INDEX idx_shipment_history_created ON shipment_status_history (created_at DESC);

-- Remembers cancellations that arrived before the order was confirmed here.
CREATE TABLE cancelled_orders (
    order_id     UUID PRIMARY KEY,
    cancelled_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
