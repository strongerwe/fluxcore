CREATE TABLE campaign (
 id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
 kind VARCHAR(12) NOT NULL, title VARCHAR(60) NOT NULL,
 stage VARCHAR(12) NOT NULL CHECK(stage IN ('DRAFT','PUBLISHED','STOPPED')),
 start_at DATETIME(6) NOT NULL, end_at DATETIME(6) NOT NULL, CHECK(start_at<end_at),
 quota INT NOT NULL CHECK(quota BETWEEN 1 AND 100000),
 queued INT NOT NULL DEFAULT 0, issued INT NOT NULL DEFAULT 0,
 CHECK(queued>=0 AND issued>=0 AND queued+issued<=quota),
 version BIGINT NOT NULL DEFAULT 1, rule_version BIGINT,
 epoch BIGINT NOT NULL DEFAULT 0, gate VARCHAR(12) NOT NULL DEFAULT 'COLD',
 CHECK(gate IN ('COLD','REBUILDING','READY')),
 creator_id BIGINT NOT NULL, editor_id BIGINT NOT NULL,
 created_at DATETIME(6) NOT NULL, updated_at DATETIME(6) NOT NULL,
 published_at DATETIME(6), stopped_at DATETIME(6),
 product_id BIGINT, sku_id BIGINT, sale_cent BIGINT,
 threshold_cent BIGINT, reduction_cent BIGINT, use_until DATETIME(6),
 CHECK(COALESCE((kind='FLASH' AND product_id>0 AND sku_id>0 AND sale_cent BETWEEN 1 AND 999999999
  AND threshold_cent IS NULL AND reduction_cent IS NULL AND use_until IS NULL)
  OR (kind='COUPON' AND threshold_cent BETWEEN 1 AND 999999999 AND reduction_cent BETWEEN 1 AND threshold_cent
  AND use_until>end_at AND product_id IS NULL AND sku_id IS NULL AND sale_cent IS NULL),FALSE)=1),
 INDEX ix_admin(kind,created_at,id), INDEX ix_list(kind,stage,end_at,id),
 INDEX ix_sku(sku_id,stage,end_at,id), INDEX ix_gate(stage,gate,end_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

CREATE TABLE operation_receipt (
 staff_id BIGINT NOT NULL, request_id CHAR(36) NOT NULL,
 action VARCHAR(16) NOT NULL, campaign_id CHAR(36) NOT NULL,
 request_hash CHAR(64) NOT NULL, result_version BIGINT NOT NULL,
 trace_id VARCHAR(64) NOT NULL, created_at DATETIME(6) NOT NULL,
 PRIMARY KEY(staff_id,request_id)
) ENGINE=InnoDB DEFAULT CHARSET=ascii COLLATE=ascii_bin;

CREATE TABLE claim (
 id CHAR(36) PRIMARY KEY, campaign_id CHAR(36) NOT NULL, customer_id BIGINT NOT NULL,
 state VARCHAR(12) NOT NULL CHECK(state IN ('QUEUED','GRANTED','FAILED')),
 reason VARCHAR(40), token CHAR(36) NOT NULL, epoch BIGINT NOT NULL,
 trace_id VARCHAR(64) NOT NULL, accepted_at DATETIME(6) NOT NULL, finished_at DATETIME(6),
 UNIQUE(campaign_id,customer_id), INDEX ix_mine(customer_id,accepted_at,id),
 INDEX ix_queue(campaign_id,state,accepted_at,id)
) ENGINE=InnoDB DEFAULT CHARSET=ascii COLLATE=ascii_bin;

CREATE TABLE benefit (
 id CHAR(36) PRIMARY KEY, claim_id CHAR(36) NOT NULL UNIQUE,
 customer_id BIGINT NOT NULL, campaign_id CHAR(36) NOT NULL, rule_version BIGINT NOT NULL,
 kind VARCHAR(12) NOT NULL, issued_at DATETIME(6) NOT NULL, expires_at DATETIME(6) NOT NULL,
 state VARCHAR(12) NOT NULL CHECK(state IN ('AVAILABLE','LOCKED','USED')),
 holder_order_no CHAR(34), version BIGINT NOT NULL DEFAULT 1,
 CHECK((state='AVAILABLE')=(holder_order_no IS NULL)),
 UNIQUE(customer_id,campaign_id), INDEX ix_buyer(customer_id,issued_at,id),
 INDEX ix_kind(customer_id,kind,issued_at,id)
) ENGINE=InnoDB DEFAULT CHARSET=ascii COLLATE=ascii_bin;

CREATE TABLE benefit_binding (
 order_no CHAR(34) PRIMARY KEY, benefit_id CHAR(36) NOT NULL, customer_id BIGINT NOT NULL,
 hold_command_id CHAR(36) NOT NULL UNIQUE, state VARCHAR(12) NOT NULL,
 CHECK(state IN ('HELD','REJECTED','RELEASED','REDEEMED')),
 reason VARCHAR(40), hold_digest CHAR(64), version BIGINT NOT NULL,
 created_at DATETIME(6) NOT NULL, updated_at DATETIME(6) NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=ascii COLLATE=ascii_bin;

CREATE TABLE marketing_outbox (
 event_id CHAR(36) PRIMARY KEY, aggregate_id VARCHAR(64) NOT NULL, event_type VARCHAR(40) NOT NULL,
 envelope JSON NOT NULL, status VARCHAR(12) NOT NULL DEFAULT 'PENDING', attempts INT NOT NULL DEFAULT 0,
 lease_id CHAR(36), due_at DATETIME(6) NOT NULL, created_at DATETIME(6) NOT NULL, last_error VARCHAR(64),
 UNIQUE(aggregate_id,event_type), INDEX ix_due(status,due_at,event_id)
) ENGINE=InnoDB DEFAULT CHARSET=ascii COLLATE=ascii_bin;

CREATE TABLE marketing_inbox (
 event_id CHAR(36) PRIMARY KEY, aggregate_id VARCHAR(64) NOT NULL, event_type VARCHAR(40) NOT NULL,
 command_id CHAR(36) NOT NULL, digest CHAR(64) NOT NULL, envelope JSON NOT NULL, received_at DATETIME(6) NOT NULL,
 UNIQUE(aggregate_id,event_type)
) ENGINE=InnoDB DEFAULT CHARSET=ascii COLLATE=ascii_bin;
CREATE TABLE trade_message_conflict (
 aggregate_id VARCHAR(64),
 id BIGINT AUTO_INCREMENT PRIMARY KEY,
 source_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 payload_digest CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 reason VARCHAR(64) NOT NULL, trace_id VARCHAR(64) NOT NULL,
 created_at DATETIME(6) NOT NULL, order_no CHAR(34),
 UNIQUE(source_id,payload_digest,reason), INDEX ix_conflict(order_no,created_at)
) ENGINE=InnoDB;
