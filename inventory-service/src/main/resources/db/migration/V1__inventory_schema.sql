CREATE TABLE warehouses (
    id      UUID PRIMARY KEY,
    code    VARCHAR(20)  NOT NULL UNIQUE,
    name    VARCHAR(120) NOT NULL,
    city    VARCHAR(80)  NOT NULL,
    region  VARCHAR(80)  NOT NULL,
    active  BOOLEAN      NOT NULL DEFAULT TRUE,
    version BIGINT       NOT NULL DEFAULT 0
);

-- The CHECK constraints are the last line of defence if application locking is ever wrong.
CREATE TABLE stock_levels (
    id                UUID PRIMARY KEY,
    sku               VARCHAR(40) NOT NULL,
    warehouse_id      UUID        NOT NULL REFERENCES warehouses (id),
    available         INTEGER     NOT NULL CHECK (available >= 0),
    reserved          INTEGER     NOT NULL DEFAULT 0 CHECK (reserved >= 0),
    reorder_threshold INTEGER     NOT NULL DEFAULT 10 CHECK (reorder_threshold >= 0),
    updated_at        TIMESTAMPTZ NOT NULL,
    UNIQUE (sku, warehouse_id)
);
CREATE INDEX idx_stock_levels_warehouse ON stock_levels (warehouse_id);
CREATE INDEX idx_stock_levels_low ON stock_levels (sku) WHERE available <= reorder_threshold;

-- reference_id is the order ID for order reservations. Uniqueness prevents reserving twice.
CREATE TABLE reservations (
    id           UUID PRIMARY KEY,
    reference_id UUID         NOT NULL UNIQUE,
    source       VARCHAR(10)  NOT NULL CHECK (source IN ('ORDER', 'MANUAL')),
    status       VARCHAR(12)  NOT NULL
        CHECK (status IN ('HELD', 'COMMITTED', 'CONSUMED', 'RELEASED', 'EXPIRED', 'REJECTED')),
    warehouse_id UUID REFERENCES warehouses (id),
    reason       VARCHAR(500),
    expires_at   TIMESTAMPTZ,
    created_at   TIMESTAMPTZ  NOT NULL,
    updated_at   TIMESTAMPTZ  NOT NULL
);
CREATE INDEX idx_reservations_expiry ON reservations (expires_at) WHERE status = 'HELD';
CREATE INDEX idx_reservations_status_created ON reservations (status, created_at DESC);

CREATE TABLE reservation_lines (
    reservation_id UUID        NOT NULL REFERENCES reservations (id) ON DELETE CASCADE,
    sku            VARCHAR(40) NOT NULL,
    quantity       INTEGER     NOT NULL CHECK (quantity > 0),
    PRIMARY KEY (reservation_id, sku)
);

CREATE TABLE inventory_movements (
    id              BIGSERIAL PRIMARY KEY,
    sku             VARCHAR(40)  NOT NULL,
    warehouse_id    UUID         NOT NULL REFERENCES warehouses (id),
    movement_type   VARCHAR(12)  NOT NULL CHECK (movement_type IN ('ADJUSTMENT', 'RESERVE', 'RELEASE', 'SHIP')),
    available_delta INTEGER      NOT NULL,
    reserved_delta  INTEGER      NOT NULL,
    available_after INTEGER      NOT NULL,
    reserved_after  INTEGER      NOT NULL,
    reference_id    UUID,
    reason          VARCHAR(500) NOT NULL,
    actor           VARCHAR(254) NOT NULL,
    created_at      TIMESTAMPTZ  NOT NULL
);
CREATE INDEX idx_movements_sku_created ON inventory_movements (sku, created_at DESC);
CREATE INDEX idx_movements_created ON inventory_movements (created_at DESC);
