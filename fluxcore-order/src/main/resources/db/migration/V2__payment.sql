-- 按实际约束名替换状态范围，避免依赖生成序号。
SET @status_rule = (SELECT constraint_name FROM information_schema.check_constraints
 WHERE constraint_schema=DATABASE() AND constraint_name LIKE 'trade_order_chk_%'
 AND check_clause LIKE '%PENDING_PAYMENT%');
SET @extend_status = CONCAT('ALTER TABLE trade_order DROP CHECK `',@status_rule,
 '`, ADD CONSTRAINT ck_trade_status CHECK (status IN (''CREATING'',''PENDING_PAYMENT'',''CLOSING'',''CLOSED'',''PAID''))');
PREPARE extend_status FROM @extend_status;
EXECUTE extend_status;
DEALLOCATE PREPARE extend_status;
ALTER TABLE trade_order
 ADD payment_no CHAR(34) CHARACTER SET ascii COLLATE ascii_bin UNIQUE,
 ADD payment_state VARCHAR(16) NOT NULL DEFAULT 'NONE',
 ADD paid_at DATETIME(6),
 ADD stock_review BOOLEAN NOT NULL DEFAULT FALSE,
 ADD CONSTRAINT ck_payment_state CHECK (payment_state IN ('NONE','PROCESSING','SUCCEEDED','CLOSED','REVIEW')
 AND (payment_state='NONE')=(payment_no IS NULL) AND (payment_state IN ('SUCCEEDED','REVIEW'))=(paid_at IS NOT NULL)),
 ADD INDEX ix_confirmation(status,stock_state,paid_at);
CREATE TABLE order_payment_inbox (
 event_id CHAR(36) PRIMARY KEY, order_no CHAR(34) NOT NULL, payment_no CHAR(34) NOT NULL,
 event_type VARCHAR(32) NOT NULL, envelope JSON NOT NULL, received_at DATETIME(6) NOT NULL,
 status VARCHAR(16) NOT NULL, UNIQUE(payment_no,event_type), INDEX ix_time(status,received_at)
) ENGINE=InnoDB DEFAULT CHARSET=ascii COLLATE=ascii_bin;

CREATE TABLE trade_message_conflict (
 id BIGINT AUTO_INCREMENT PRIMARY KEY,
 source_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 payload_digest CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 reason VARCHAR(64) NOT NULL, trace_id VARCHAR(64) NOT NULL,
 created_at DATETIME(6) NOT NULL, order_no CHAR(34),
 UNIQUE(source_id,payload_digest,reason), INDEX ix_conflict(order_no,created_at)
) ENGINE=InnoDB;
