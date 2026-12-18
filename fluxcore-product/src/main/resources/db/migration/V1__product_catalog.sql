-- MySQL 8.4 · 仅在已核对的空商品库执行一次。DDL 逐条提交，遇错保留现场。
-- 时间由应用按 UTC 写入。规格规范化、不可变字段与聚合版本由 Product 校验。

CREATE TABLE category (
    id BIGINT NOT NULL AUTO_INCREMENT,
    code VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    name VARCHAR(64) NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    version BIGINT NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_category_code (code),
    CHECK (CHAR_LENGTH(code) BETWEEN 2 AND 32 AND code NOT REGEXP '[^A-Z0-9_-]'),
    UNIQUE KEY uk_category_name (name),
    CHECK (CHAR_LENGTH(TRIM(name)) > 0),
    CHECK (enabled IN (0, 1)),
    CHECK (version BETWEEN 0 AND 9007199254740991)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE brand (
    id BIGINT NOT NULL AUTO_INCREMENT,
    code VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    name VARCHAR(64) NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    version BIGINT NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_brand_code (code),
    CHECK (CHAR_LENGTH(code) BETWEEN 2 AND 32 AND code NOT REGEXP '[^A-Z0-9_-]'),
    UNIQUE KEY uk_brand_name (name),
    CHECK (CHAR_LENGTH(TRIM(name)) > 0),
    CHECK (enabled IN (0, 1)),
    CHECK (version BETWEEN 0 AND 9007199254740991)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE product_spu (
    id BIGINT NOT NULL AUTO_INCREMENT,
    code VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    name VARCHAR(120) NOT NULL,
    category_id BIGINT NOT NULL,
    brand_id BIGINT NOT NULL,
    status VARCHAR(12) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'DRAFT',
    version BIGINT NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_product_spu_code (code),
    CHECK (CHAR_LENGTH(code) BETWEEN 2 AND 32 AND code NOT REGEXP '[^A-Z0-9_-]'),
    KEY idx_spu_category_status (category_id, status, id),
    KEY idx_spu_brand_status (brand_id, status, id),
    KEY idx_spu_status (status, id),
    CONSTRAINT fk_spu_category FOREIGN KEY (category_id) REFERENCES category (id) ON DELETE RESTRICT,
    CONSTRAINT fk_spu_brand FOREIGN KEY (brand_id) REFERENCES brand (id) ON DELETE RESTRICT,
    CHECK (CHAR_LENGTH(TRIM(name)) > 0),
    CHECK (CAST(status AS BINARY) IN ('DRAFT', 'ONLINE', 'OFFLINE')),
    CHECK (version BETWEEN 0 AND 9007199254740991)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE product_sku (
    id BIGINT NOT NULL AUTO_INCREMENT,
    code VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    spu_id BIGINT NOT NULL,
    specs JSON NOT NULL,
    spec_key VARBINARY(768) NOT NULL,
    price_cent BIGINT NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_product_sku_code (code),
    CHECK (CHAR_LENGTH(code) BETWEEN 2 AND 32 AND code NOT REGEXP '[^A-Z0-9_-]'),
    UNIQUE KEY uk_sku_combination (spu_id, spec_key),
    KEY idx_sku_min_price (spu_id, enabled, price_cent),
    CONSTRAINT fk_sku_spu FOREIGN KEY (spu_id) REFERENCES product_spu (id) ON DELETE RESTRICT,
    CHECK (JSON_TYPE(specs) = 'OBJECT' AND JSON_LENGTH(specs) <= 3),
    CHECK (price_cent BETWEEN 1 AND 999999999),
    CHECK (enabled IN (0, 1))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE product_audit (
    id BIGINT NOT NULL AUTO_INCREMENT,
    target_type VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    target_id BIGINT NOT NULL,
    actor_id BIGINT NOT NULL,
    action VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    trace_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    changes JSON NOT NULL,
    version BIGINT NOT NULL,
    created_at DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_audit_target_version (target_type, target_id, version),
    CHECK (CAST(target_type AS BINARY) IN ('CATEGORY', 'BRAND', 'SPU')),
    CHECK (CAST(action AS BINARY) IN ('CREATE', 'EDIT', 'PUBLISH', 'UNPUBLISH')),
    CHECK (target_id > 0 AND actor_id > 0),
    CHECK (version BETWEEN 0 AND 9007199254740991)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
