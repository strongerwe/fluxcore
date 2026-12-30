CREATE TABLE after_sale (
 id BIGINT AUTO_INCREMENT PRIMARY KEY, case_no CHAR(34) NOT NULL UNIQUE, order_id BIGINT NOT NULL,
 order_no CHAR(34) NOT NULL, payment_no CHAR(34) NOT NULL, customer_id BIGINT NOT NULL,
 amount_cent BIGINT NOT NULL CHECK(amount_cent>0), currency CHAR(3) NOT NULL CHECK(currency='CNY'),
 type VARCHAR(32) NOT NULL CHECK(type IN ('REFUND_ONLY','RETURN_REFUND')),
 state VARCHAR(32) NOT NULL CHECK(state IN ('PENDING_REVIEW','REJECTED','WITHDRAWN','WAIT_RETURN',
 'WAIT_INSPECTION','REFUNDING','RESTOCKING','COMPLETED','REVIEW')),
 reason VARCHAR(32) NOT NULL, review_stage VARCHAR(32), version BIGINT NOT NULL DEFAULT 0,
 refund_at DATETIME(6), restocked_at DATETIME(6), deadline_at DATETIME(6),
 created_at DATETIME(6) NOT NULL, updated_at DATETIME(6) NOT NULL,
 guard_order_id BIGINT GENERATED ALWAYS AS (IF(state IN ('REJECTED','WITHDRAWN'),NULL,order_id)) STORED,
 UNIQUE(guard_order_id), FOREIGN KEY(order_id) REFERENCES trade_order(id),
 INDEX ix_history(order_id,id), INDEX ix_number(order_no,id), INDEX ix_state(state,id)
) ENGINE=InnoDB DEFAULT CHARSET=ascii COLLATE=ascii_bin;
CREATE TABLE after_sale_return (
 case_id BIGINT PRIMARY KEY, carrier VARCHAR(16) NOT NULL, tracking_no VARCHAR(40) NOT NULL,
 sent_at DATETIME(6) NOT NULL, UNIQUE(carrier,tracking_no), FOREIGN KEY(case_id) REFERENCES after_sale(id)
) ENGINE=InnoDB DEFAULT CHARSET=ascii COLLATE=ascii_bin;
CREATE TABLE after_sale_action (
 id BIGINT AUTO_INCREMENT PRIMARY KEY, case_id BIGINT NOT NULL, actor_id BIGINT NOT NULL,
 domain VARCHAR(12) NOT NULL, request_id CHAR(36) NOT NULL, action VARCHAR(32) NOT NULL,
 before_state VARCHAR(32), after_state VARCHAR(32) NOT NULL, reason_code VARCHAR(32),
 digest BINARY(32) NOT NULL, trace_id VARCHAR(64) NOT NULL, created_at DATETIME(6) NOT NULL,
 FOREIGN KEY(case_id) REFERENCES after_sale(id), UNIQUE(domain,actor_id,request_id), INDEX ix_case(case_id,id)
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
