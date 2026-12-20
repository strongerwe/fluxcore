CREATE TABLE inventory_delivery (
    event_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
    FOREIGN KEY(event_id) REFERENCES inventory_outbox(event_id),
    status VARCHAR(12) NOT NULL DEFAULT 'PENDING',
    attempts INT NOT NULL DEFAULT 0,
    due_at DATETIME(6) NOT NULL,
    lease_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin,
    last_error VARCHAR(64),
    INDEX ix_delivery(status,due_at,event_id)
) ENGINE=InnoDB;
