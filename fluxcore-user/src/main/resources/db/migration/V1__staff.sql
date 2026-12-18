-- 仅供隔离环境的独立迁移身份执行。遇到同名对象立即失败。
CREATE TABLE staff_account (
    id BIGINT NOT NULL AUTO_INCREMENT,
    login VARCHAR(64) COLLATE utf8mb4_0900_bin NOT NULL,
    display_name VARCHAR(64) NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    role_code VARCHAR(16) COLLATE utf8mb4_0900_bin NOT NULL DEFAULT 'READ_ONLY',
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    row_version BIGINT NOT NULL DEFAULT 0,
    session_version BIGINT NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_staff_login (login),
    CONSTRAINT ck_staff_login CHECK (REGEXP_LIKE(login, '^[a-z0-9_-]{3,64}$', 'c')),
    CONSTRAINT ck_staff_display CHECK (CHAR_LENGTH(TRIM(display_name)) > 0),
    CONSTRAINT ck_staff_role CHECK (role_code IN ('ADMIN', 'READ_ONLY')),
    CONSTRAINT ck_staff_enabled CHECK (enabled IN (0, 1)),
    CONSTRAINT ck_staff_row CHECK (row_version BETWEEN 0 AND 9007199254740991),
    CONSTRAINT ck_staff_session CHECK (session_version >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE staff_audit (
    id BIGINT NOT NULL AUTO_INCREMENT,
    actor_id BIGINT NULL,
    target_id BIGINT NOT NULL,
    action VARCHAR(32) COLLATE utf8mb4_0900_bin NOT NULL,
    before_state JSON NULL,
    after_state JSON NOT NULL,
    trace_id VARCHAR(64) COLLATE utf8mb4_0900_bin NOT NULL,
    created_at DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    KEY idx_audit_target_time (target_id, created_at, id),
    KEY idx_audit_actor_time (actor_id, created_at, id),
    KEY idx_audit_trace (trace_id),
    CONSTRAINT fk_audit_target FOREIGN KEY (target_id) REFERENCES staff_account (id),
    CONSTRAINT fk_audit_actor FOREIGN KEY (actor_id) REFERENCES staff_account (id),
    CONSTRAINT ck_audit_action CHECK (action IN ('BOOTSTRAP','CREATE','EDIT_PROFILE','CHANGE_ROLE','ENABLE','DISABLE')),
    CONSTRAINT ck_audit_actor CHECK ((action = 'BOOTSTRAP') = (actor_id IS NULL)),
    CONSTRAINT ck_audit_before CHECK (
        (action IN ('BOOTSTRAP','CREATE') AND before_state IS NULL) OR
        (action NOT IN ('BOOTSTRAP','CREATE') AND before_state IS NOT NULL AND JSON_TYPE(before_state) = 'OBJECT')
    ),
    CONSTRAINT ck_audit_after CHECK (JSON_TYPE(after_state) = 'OBJECT'),
    CONSTRAINT ck_audit_trace CHECK (REGEXP_LIKE(trace_id, '^[A-Za-z0-9_-]{1,64}$','c'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
