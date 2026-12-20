CREATE TABLE address_book (
    customer_id BIGINT PRIMARY KEY,
    version BIGINT NOT NULL DEFAULT 0 CHECK (version >= 0),
    default_id BIGINT NULL,
    FOREIGN KEY (customer_id) REFERENCES customer_account(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE shipping_address (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    customer_id BIGINT NOT NULL,
    recipient VARCHAR(40) NOT NULL,
    phone CHAR(11) CHARACTER SET ascii NOT NULL,
    province VARCHAR(40) NOT NULL,
    city VARCHAR(40) NOT NULL,
    district VARCHAR(40) NOT NULL,
    detail VARCHAR(160) NOT NULL,
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    INDEX ix_address_owner (customer_id,id),
    FOREIGN KEY (customer_id) REFERENCES address_book(customer_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
