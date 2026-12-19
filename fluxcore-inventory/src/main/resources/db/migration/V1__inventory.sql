CREATE TABLE stock (
    sku_id BIGINT PRIMARY KEY CHECK (sku_id > 0),
    product_id BIGINT NOT NULL CHECK (product_id > 0),
    on_hand INT NOT NULL CHECK (on_hand BETWEEN 0 AND 999999999),
    reserved INT NOT NULL,
    version BIGINT NOT NULL CHECK (version > 0),
    updated_at DATETIME(6) NOT NULL,
    CHECK (reserved BETWEEN 0 AND on_hand)
) ENGINE=InnoDB;

CREATE TABLE adjustment_receipt (
    staff_id BIGINT NOT NULL,
    request_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    request_hash BINARY(32) NOT NULL,
    result JSON,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (staff_id, request_id)
) ENGINE=InnoDB;

CREATE TABLE stock_movement (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    sku_id BIGINT NOT NULL,
    version BIGINT NOT NULL,
    kind VARCHAR(24) NOT NULL CHECK (kind IN ('INIT','ADJUST','RESERVE','CONFIRM','RELEASE')),
    before_on_hand INT NOT NULL,
    before_reserved INT NOT NULL,
    after_on_hand INT NOT NULL,
    after_reserved INT NOT NULL,
    actor VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    reason VARCHAR(200) NOT NULL,
    source_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    trace_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    created_at DATETIME(6) NOT NULL,
    UNIQUE (sku_id,version),
    INDEX ix_history (sku_id,id)
) ENGINE=InnoDB;

CREATE TABLE reservation (
    order_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
    state VARCHAR(24) NOT NULL CHECK (state IN ('NEW','RESERVED','RELEASED','CONFIRMED','REJECTED')),
    version BIGINT NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    lines_hash BINARY(32),
    reason VARCHAR(200) NOT NULL
) ENGINE=InnoDB;

CREATE TABLE reservation_line (
    order_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    sku_id BIGINT NOT NULL,
    quantity INT NOT NULL CHECK (quantity BETWEEN 1 AND 999999999),
    PRIMARY KEY (order_id,sku_id)
) ENGINE=InnoDB;

CREATE TABLE command_receipt (
    command_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
    order_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    kind VARCHAR(24) NOT NULL CHECK (kind IN ('RESERVE','CONFIRM','RELEASE')),
    request_hash BINARY(32) NOT NULL,
    result JSON,
    created_at DATETIME(6) NOT NULL
) ENGINE=InnoDB;

CREATE TABLE inventory_outbox (
    event_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
    aggregate_type VARCHAR(24) NOT NULL,
    aggregate_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    aggregate_version BIGINT NOT NULL,
    event_type VARCHAR(64) NOT NULL,
    envelope JSON NOT NULL,
    status VARCHAR(24) NOT NULL CHECK (status IN ('PENDING','SENT','DEAD')),
    created_at DATETIME(6) NOT NULL,
    UNIQUE (aggregate_type,aggregate_id,aggregate_version)
) ENGINE=InnoDB;
