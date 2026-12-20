CREATE TABLE order_preview (
    preview_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
    customer_id BIGINT NOT NULL,
    source VARCHAR(8) NOT NULL,
    cart_version BIGINT,
    address_id BIGINT NOT NULL,
    address_version BIGINT NOT NULL,
    snapshot JSON NOT NULL,
    created_at DATETIME(6) NOT NULL,
    expires_at DATETIME(6) NOT NULL,
    order_no CHAR(34) CHARACTER SET ascii COLLATE ascii_bin UNIQUE,
    INDEX ix_expiry(expires_at,preview_id)
) ENGINE=InnoDB;

CREATE TABLE trade_order (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    order_no CHAR(34) CHARACTER SET ascii COLLATE ascii_bin NOT NULL UNIQUE,
    preview_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL UNIQUE,
    customer_id BIGINT NOT NULL,
    source VARCHAR(8) NOT NULL,
    cart_version BIGINT,
    shipping JSON NOT NULL,
    amount_cent BIGINT NOT NULL CHECK(amount_cent>=0),
    status VARCHAR(24) NOT NULL CHECK(status IN ('CREATING','PENDING_PAYMENT','CLOSING','CLOSED')),
    stock_state VARCHAR(16) NOT NULL DEFAULT 'UNKNOWN',
    close_reason VARCHAR(32),
    version BIGINT NOT NULL DEFAULT 1,
    stock_version BIGINT NOT NULL DEFAULT 0,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    deadline_at DATETIME(6),
    reserved_at DATETIME(6),
    closed_at DATETIME(6),
    CHECK((source='CART' AND cart_version IS NOT NULL AND cart_version>=0)
        OR (source='DIRECT' AND cart_version IS NULL)),
    UNIQUE(customer_id,cart_version),
    INDEX ix_owner(customer_id,id),
    INDEX ix_timeout(status,deadline_at,id)
) ENGINE=InnoDB;

CREATE TABLE order_line (
    order_id BIGINT NOT NULL,
    product_id BIGINT NOT NULL,
    sku_id BIGINT NOT NULL,
    name VARCHAR(255) NOT NULL,
    specs JSON NOT NULL,
    unit_price_cent INT NOT NULL CHECK(unit_price_cent BETWEEN 0 AND 999999999),
    quantity INT NOT NULL CHECK(quantity BETWEEN 1 AND 99),
    line_cent BIGINT NOT NULL, CHECK(line_cent=CAST(unit_price_cent AS SIGNED)*quantity),
    PRIMARY KEY(order_id,sku_id),
    FOREIGN KEY(order_id) REFERENCES trade_order(id)
) ENGINE=InnoDB;

CREATE TABLE order_inbox (
    event_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
    order_no CHAR(34) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    stock_version BIGINT NOT NULL,
    envelope JSON NOT NULL,
    status VARCHAR(16) NOT NULL,
    received_at DATETIME(6) NOT NULL,
    UNIQUE(order_no,stock_version),
    INDEX ix_gap(status,received_at)
) ENGINE=InnoDB;

CREATE TABLE order_outbox (
    event_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
    order_no CHAR(34) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    event_type VARCHAR(32) NOT NULL,
    envelope JSON NOT NULL,
    created_at DATETIME(6) NOT NULL,
    UNIQUE(order_no,event_type),
    status VARCHAR(12) NOT NULL DEFAULT 'PENDING',
    attempts INT NOT NULL DEFAULT 0,
    due_at DATETIME(6) NOT NULL,
    lease_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin,
    last_error VARCHAR(64),
    INDEX ix_delivery(status,due_at,event_id)
) ENGINE=InnoDB;
