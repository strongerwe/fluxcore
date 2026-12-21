CREATE TABLE payment_order (
 payment_no CHAR(34) PRIMARY KEY, order_no CHAR(34) NOT NULL UNIQUE,
 start_command_id CHAR(36) NOT NULL UNIQUE, close_command_id CHAR(36) UNIQUE,
 amount_cent BIGINT NOT NULL CHECK(amount_cent>=0), currency CHAR(3) NOT NULL CHECK(currency='CNY'),
 expires_at DATETIME(6) NOT NULL, state VARCHAR(12) NOT NULL CHECK(state IN ('PENDING','CLOSED','SUCCEEDED')),
 version BIGINT NOT NULL DEFAULT 1, created_at DATETIME(6) NOT NULL, updated_at DATETIME(6) NOT NULL,
 paid_at DATETIME(6), CHECK ((state='SUCCEEDED')=(paid_at IS NOT NULL)), INDEX ix_expire(state,expires_at)
) ENGINE=InnoDB DEFAULT CHARSET=ascii COLLATE=ascii_bin;
CREATE TABLE simulated_callback (
 callback_id CHAR(36) PRIMARY KEY, payment_no CHAR(34) NOT NULL UNIQUE, transaction_no CHAR(34) NOT NULL UNIQUE,
 payload JSON NOT NULL, status VARCHAR(12) NOT NULL, due_at DATETIME(6) NOT NULL,
 attempts INT NOT NULL DEFAULT 0, last_error VARCHAR(64), INDEX ix_due(status,due_at,callback_id)
) ENGINE=InnoDB DEFAULT CHARSET=ascii COLLATE=ascii_bin;
CREATE TABLE payment_ledger (
 transaction_no CHAR(34) PRIMARY KEY, payment_no CHAR(34) NOT NULL UNIQUE, callback_id CHAR(36) NOT NULL UNIQUE,
 order_no CHAR(34) NOT NULL UNIQUE, amount_cent BIGINT NOT NULL CHECK(amount_cent>=0),
 currency CHAR(3) NOT NULL CHECK(currency='CNY'), paid_at DATETIME(6) NOT NULL, trace_id VARCHAR(64) NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=ascii COLLATE=ascii_bin;
CREATE TABLE payment_inbox (
 event_id CHAR(36) PRIMARY KEY, order_no CHAR(34) NOT NULL, event_type VARCHAR(32) NOT NULL,
 envelope JSON NOT NULL, received_at DATETIME(6) NOT NULL, UNIQUE(order_no,event_type)
) ENGINE=InnoDB DEFAULT CHARSET=ascii COLLATE=ascii_bin;
CREATE TABLE payment_outbox (
 event_id CHAR(36) PRIMARY KEY, order_no CHAR(34) NOT NULL UNIQUE, event_type VARCHAR(32) NOT NULL,
 envelope JSON NOT NULL, created_at DATETIME(6) NOT NULL, status VARCHAR(12) NOT NULL DEFAULT 'PENDING',
 attempts INT NOT NULL DEFAULT 0, due_at DATETIME(6) NOT NULL, lease_id CHAR(36), last_error VARCHAR(64),
 INDEX ix_delivery(status,due_at,event_id)
) ENGINE=InnoDB DEFAULT CHARSET=ascii COLLATE=ascii_bin;

CREATE TABLE trade_message_conflict (
 id BIGINT AUTO_INCREMENT PRIMARY KEY,
 source_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 payload_digest CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 reason VARCHAR(64) NOT NULL, trace_id VARCHAR(64) NOT NULL,
 created_at DATETIME(6) NOT NULL, order_no CHAR(34),
 UNIQUE(source_id,payload_digest,reason), INDEX ix_conflict(order_no,created_at)
) ENGINE=InnoDB;
