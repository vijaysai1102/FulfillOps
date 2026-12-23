CREATE SEQUENCE order_number_seq;

CREATE TABLE orders (
    id                 UUID PRIMARY KEY,
    order_number       VARCHAR(30)    NOT NULL UNIQUE,
    customer_id        UUID           NOT NULL,
    customer_email     VARCHAR(254)   NOT NULL,
    status             VARCHAR(25)    NOT NULL CHECK (status IN ('PENDING', 'RESERVING_INVENTORY', 'CONFIRMED',
        'PROCESSING', 'SHIPPED', 'DELIVERED', 'CANCELLATION_PENDING', 'CANCELLED', 'FAILED')),
    payment_status     VARCHAR(12)    NOT NULL CHECK (payment_status IN ('PENDING', 'AUTHORIZED', 'VOIDED')),
    currency           CHAR(3)        NOT NULL,
    total_amount       NUMERIC(14, 2) NOT NULL CHECK (total_amount > 0),
    recipient          VARCHAR(120)   NOT NULL,
    address_line       VARCHAR(200)   NOT NULL,
    city               VARCHAR(80)    NOT NULL,
    region             VARCHAR(80)    NOT NULL,
    postal_code        VARCHAR(20)    NOT NULL,
    country            CHAR(2)        NOT NULL,
    warehouse_code     VARCHAR(20),
    tracking_reference VARCHAR(40),
    failure_reason     VARCHAR(500),
    correlation_id     VARCHAR(64)    NOT NULL,
    created_at         TIMESTAMPTZ    NOT NULL,
    updated_at         TIMESTAMPTZ    NOT NULL,
    version            BIGINT         NOT NULL DEFAULT 0
);
CREATE INDEX idx_orders_customer_created ON orders (customer_id, created_at DESC);
CREATE INDEX idx_orders_status_created ON orders (status, created_at DESC);
CREATE INDEX idx_orders_created ON orders (created_at DESC);

-- SKU, name and price are copies taken when the order was placed.
CREATE TABLE order_items (
    id         UUID PRIMARY KEY,
    order_id   UUID           NOT NULL REFERENCES orders (id) ON DELETE CASCADE,
    product_id UUID           NOT NULL,
    sku        VARCHAR(40)    NOT NULL,
    name       VARCHAR(160)   NOT NULL,
    unit_price NUMERIC(12, 2) NOT NULL CHECK (unit_price > 0),
    quantity   INTEGER        NOT NULL CHECK (quantity > 0),
    line_total NUMERIC(14, 2) NOT NULL,
    UNIQUE (order_id, product_id)
);

CREATE TABLE order_status_history (
    id          BIGSERIAL PRIMARY KEY,
    order_id    UUID         NOT NULL REFERENCES orders (id) ON DELETE CASCADE,
    event_type  VARCHAR(60)  NOT NULL,
    from_status VARCHAR(25),
    to_status   VARCHAR(25)  NOT NULL,
    detail      VARCHAR(500),
    actor       VARCHAR(254) NOT NULL,
    created_at  TIMESTAMPTZ  NOT NULL
);
CREATE INDEX idx_order_history_order ON order_status_history (order_id, id);
CREATE INDEX idx_order_history_created ON order_status_history (created_at DESC);

CREATE TABLE saga_instances (
    order_id   UUID PRIMARY KEY REFERENCES orders (id) ON DELETE CASCADE,
    step       VARCHAR(40) NOT NULL CHECK (step IN ('AWAITING_RESERVATION', 'AWAITING_FULFILLMENT',
        'AWAITING_FULFILLMENT_CANCELLATION', 'AWAITING_RELEASE', 'COMPLETED')),
    attempts   INTEGER     NOT NULL,
    deadline   TIMESTAMPTZ,
    last_error VARCHAR(500),
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL
);
CREATE INDEX idx_saga_deadline ON saga_instances (deadline) WHERE deadline IS NOT NULL;

-- Written before the order inside the same transaction, hence the deferred foreign key.
CREATE TABLE idempotency_records (
    customer_id     UUID         NOT NULL,
    idempotency_key VARCHAR(100) NOT NULL,
    request_hash    CHAR(64)     NOT NULL,
    order_id        UUID         NOT NULL REFERENCES orders (id) ON DELETE CASCADE DEFERRABLE INITIALLY DEFERRED,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    PRIMARY KEY (customer_id, idempotency_key)
);
