
CREATE TABLE trade_message_conflict (
 id BIGINT AUTO_INCREMENT PRIMARY KEY,
 source_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 payload_digest CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 reason VARCHAR(64) NOT NULL, trace_id VARCHAR(64) NOT NULL,
 created_at DATETIME(6) NOT NULL, order_no CHAR(34),
 UNIQUE(source_id,payload_digest,reason), INDEX ix_conflict(order_no,created_at)
) ENGINE=InnoDB;
