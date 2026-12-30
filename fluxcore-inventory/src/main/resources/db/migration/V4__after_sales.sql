SET SESSION lock_wait_timeout=5;
SET @old_check=(SELECT c.constraint_name FROM information_schema.check_constraints c
 JOIN information_schema.table_constraints t USING(constraint_schema,constraint_name)
 WHERE c.constraint_schema=DATABASE() AND t.table_name='stock_movement'
 AND c.check_clause LIKE '%kind%' AND c.check_clause LIKE '%RELEASE%');
SET @ddl=CONCAT('ALTER TABLE stock_movement DROP CHECK `',@old_check,
 '`, ADD CONSTRAINT ck_movement_kind CHECK (kind IN (''INIT'',''ADJUST'',''RESERVE'',''CONFIRM'',''RELEASE'',''RESTOCK''))');
PREPARE change_kind FROM @ddl;
EXECUTE change_kind;
DEALLOCATE PREPARE change_kind;
CREATE TABLE after_sale_restock (
 case_no CHAR(34) PRIMARY KEY, order_no CHAR(34) NOT NULL UNIQUE, refund_no CHAR(34) NOT NULL UNIQUE,
 command_id CHAR(36) NOT NULL UNIQUE, digest BINARY(32) NOT NULL, created_at DATETIME(6) NOT NULL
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
