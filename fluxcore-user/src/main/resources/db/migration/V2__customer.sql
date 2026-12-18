-- 仅限独立迁移身份执行。已有同名对象时停止，禁止覆盖。
CREATE TABLE customer_account (
    id BIGINT NOT NULL AUTO_INCREMENT,
    login VARCHAR(64) COLLATE utf8mb4_0900_bin NOT NULL,
    display_name VARCHAR(64) NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    session_version BIGINT NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_customer_login (login),
    CONSTRAINT ck_customer_login CHECK (REGEXP_LIKE(login, '^[a-z0-9_-]{3,64}$', 'c')),
    CONSTRAINT ck_customer_display CHECK (CHAR_LENGTH(TRIM(display_name)) > 0),
    CONSTRAINT ck_customer_enabled CHECK (enabled IN (0, 1)),
    CONSTRAINT ck_customer_session CHECK (session_version >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
