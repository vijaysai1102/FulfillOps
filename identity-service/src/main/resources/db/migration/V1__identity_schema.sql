CREATE TABLE users (
    id            UUID PRIMARY KEY,
    email         VARCHAR(254) NOT NULL,
    password_hash VARCHAR(100) NOT NULL,
    full_name     VARCHAR(120) NOT NULL,
    enabled       BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at    TIMESTAMPTZ  NOT NULL,
    updated_at    TIMESTAMPTZ  NOT NULL,
    version       BIGINT       NOT NULL DEFAULT 0
);
CREATE UNIQUE INDEX uq_users_email ON users (lower(email));

CREATE TABLE roles (
    name        VARCHAR(40) PRIMARY KEY,
    description VARCHAR(200) NOT NULL
);

CREATE TABLE role_permissions (
    role_name  VARCHAR(40) NOT NULL REFERENCES roles (name),
    permission VARCHAR(60) NOT NULL,
    PRIMARY KEY (role_name, permission)
);

CREATE TABLE user_roles (
    user_id   UUID        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    role_name VARCHAR(40) NOT NULL REFERENCES roles (name),
    PRIMARY KEY (user_id, role_name)
);
CREATE INDEX idx_user_roles_role ON user_roles (role_name);

CREATE TABLE refresh_tokens (
    id         UUID PRIMARY KEY,
    user_id    UUID        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    family_id  UUID        NOT NULL,
    token_hash CHAR(64)    NOT NULL UNIQUE,
    created_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    revoked_at TIMESTAMPTZ
);
CREATE INDEX idx_refresh_tokens_family ON refresh_tokens (family_id);
CREATE INDEX idx_refresh_tokens_user ON refresh_tokens (user_id);

INSERT INTO roles (name, description) VALUES
    ('OPERATIONS_ADMIN', 'Full access, including users and system health'),
    ('INVENTORY_MANAGER', 'Maintains the catalog and warehouse stock'),
    ('FULFILLMENT_OPERATOR', 'Picks, packs and ships confirmed orders'),
    ('CUSTOMER', 'Creates and tracks own orders');

INSERT INTO role_permissions (role_name, permission) VALUES
    ('OPERATIONS_ADMIN', 'product:write'), ('OPERATIONS_ADMIN', 'inventory:read'),
    ('OPERATIONS_ADMIN', 'inventory:write'), ('OPERATIONS_ADMIN', 'order:create'),
    ('OPERATIONS_ADMIN', 'order:read-all'), ('OPERATIONS_ADMIN', 'order:cancel-all'),
    ('OPERATIONS_ADMIN', 'fulfillment:read'), ('OPERATIONS_ADMIN', 'fulfillment:write'),
    ('OPERATIONS_ADMIN', 'report:read'), ('OPERATIONS_ADMIN', 'user:manage'),
    ('OPERATIONS_ADMIN', 'system:read'),
    ('INVENTORY_MANAGER', 'product:write'), ('INVENTORY_MANAGER', 'inventory:read'),
    ('INVENTORY_MANAGER', 'inventory:write'), ('INVENTORY_MANAGER', 'order:read-all'),
    ('INVENTORY_MANAGER', 'report:read'),
    ('FULFILLMENT_OPERATOR', 'inventory:read'), ('FULFILLMENT_OPERATOR', 'order:read-all'),
    ('FULFILLMENT_OPERATOR', 'fulfillment:read'), ('FULFILLMENT_OPERATOR', 'fulfillment:write'),
    ('FULFILLMENT_OPERATOR', 'report:read'),
    ('CUSTOMER', 'order:create');
