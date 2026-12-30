CREATE TABLE order_fulfillment (
    order_id BIGINT PRIMARY KEY,
    carrier VARCHAR(16) NOT NULL,
    tracking_no VARCHAR(40) NOT NULL,
    shipped_at DATETIME(6) NOT NULL,
    shipped_by BIGINT NOT NULL,
    ship_trace VARCHAR(64) NOT NULL,
    received_at DATETIME(6),
    received_by BIGINT,
    receive_trace VARCHAR(64),
    CONSTRAINT fk_fulfillment_order FOREIGN KEY (order_id) REFERENCES trade_order(id),
    CONSTRAINT uk_carrier_tracking UNIQUE (carrier, tracking_no),
    CONSTRAINT ck_carrier CHECK (carrier IN ('SF','ZTO','YTO','JD')),
    CONSTRAINT ck_receipt CHECK (
        (received_at IS NULL AND received_by IS NULL AND receive_trace IS NULL)
        OR (received_at IS NOT NULL AND received_at >= shipped_at
            AND received_by IS NOT NULL AND receive_trace IS NOT NULL))
) ENGINE=InnoDB DEFAULT CHARSET=ascii COLLATE=ascii_bin;
