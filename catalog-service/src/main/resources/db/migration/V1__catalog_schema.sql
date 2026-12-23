CREATE EXTENSION IF NOT EXISTS pg_trgm;

CREATE TABLE categories (
    id          UUID PRIMARY KEY,
    name        VARCHAR(80)  NOT NULL,
    description VARCHAR(300) NOT NULL DEFAULT '',
    created_at  TIMESTAMPTZ  NOT NULL,
    version     BIGINT       NOT NULL DEFAULT 0
);
CREATE UNIQUE INDEX uq_categories_name ON categories (lower(name));

CREATE TABLE products (
    id          UUID PRIMARY KEY,
    sku         VARCHAR(40)    NOT NULL UNIQUE,
    name        VARCHAR(160)   NOT NULL,
    description VARCHAR(2000)  NOT NULL DEFAULT '',
    category_id UUID           NOT NULL REFERENCES categories (id),
    price       NUMERIC(12, 2) NOT NULL CHECK (price > 0),
    currency    CHAR(3)        NOT NULL DEFAULT 'USD',
    status      VARCHAR(20)    NOT NULL CHECK (status IN ('ACTIVE', 'INACTIVE', 'DISCONTINUED')),
    created_at  TIMESTAMPTZ    NOT NULL,
    updated_at  TIMESTAMPTZ    NOT NULL,
    version     BIGINT         NOT NULL DEFAULT 0
);
CREATE INDEX idx_products_category ON products (category_id);
CREATE INDEX idx_products_status_name ON products (status, name);
CREATE INDEX idx_products_price ON products (price);
