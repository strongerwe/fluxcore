CREATE TABLE refund_ledger (
 refund_no CHAR(34) PRIMARY KEY, case_no CHAR(34) NOT NULL UNIQUE, payment_no CHAR(34) NOT NULL UNIQUE,
 order_no CHAR(34) NOT NULL UNIQUE, command_id CHAR(36) NOT NULL UNIQUE,
 amount_cent BIGINT NOT NULL CHECK(amount_cent>0), currency CHAR(3) NOT NULL CHECK(currency='CNY'),
 trace_id VARCHAR(64) NOT NULL, created_at DATETIME(6) NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=ascii COLLATE=ascii_bin;

CREATE TABLE after_sale_outbox (
 event_id CHAR(36) PRIMARY KEY, case_no CHAR(34) NOT NULL, event_type VARCHAR(40) NOT NULL,
 command_id CHAR(36) NOT NULL, digest BINARY(32) NOT NULL, trace_id VARCHAR(64) NOT NULL,
 envelope JSON NOT NULL, status VARCHAR(16) NOT NULL DEFAULT 'PENDING', attempts INT NOT NULL DEFAULT 0,
 due_at DATETIME(6) NOT NULL, lease_id CHAR(36), last_error VARCHAR(64), created_at DATETIME(6) NOT NULL,
 UNIQUE(case_no,event_type), INDEX ix_due(status,due_at,event_id)
) ENGINE=InnoDB DEFAULT CHARSET=ascii COLLATE=ascii_bin;
CREATE TABLE after_sale_inbox (
 event_id CHAR(36) PRIMARY KEY, case_no CHAR(34) NOT NULL, event_type VARCHAR(40) NOT NULL,
 command_id CHAR(36) NOT NULL, digest BINARY(32) NOT NULL, status VARCHAR(16) NOT NULL,
 trace_id VARCHAR(64) NOT NULL, created_at DATETIME(6) NOT NULL, INDEX ix_command(command_id,event_type)
) ENGINE=InnoDB DEFAULT CHARSET=ascii COLLATE=ascii_bin;
CREATE TABLE after_sale_conflict (
 id BIGINT AUTO_INCREMENT PRIMARY KEY, event_id CHAR(36) NOT NULL, reason VARCHAR(48) NOT NULL,
 digest BINARY(32) NOT NULL, trace_id VARCHAR(64) NOT NULL, created_at DATETIME(6) NOT NULL,
 UNIQUE(event_id,reason,digest)
) ENGINE=InnoDB DEFAULT CHARSET=ascii COLLATE=ascii_bin;
