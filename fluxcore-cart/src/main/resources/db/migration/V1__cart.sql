CREATE TABLE cart_header (
    customer_id BIGINT PRIMARY KEY CHECK (customer_id > 0),
    version BIGINT NOT NULL DEFAULT 0 CHECK (version >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE cart_item (
    customer_id BIGINT NOT NULL,
    sku_id BIGINT NOT NULL CHECK (sku_id > 0),
    product_id BIGINT NOT NULL CHECK (product_id > 0),
    quantity SMALLINT NOT NULL CHECK (quantity BETWEEN 1 AND 99),
    selected BOOLEAN NOT NULL DEFAULT TRUE CHECK (selected IN (0,1)),
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    PRIMARY KEY (customer_id,sku_id),
    FOREIGN KEY (customer_id) REFERENCES cart_header(customer_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
