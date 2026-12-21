ALTER TABLE trade_order
 ADD promotion JSON,
 ADD benefit_state VARCHAR(16) NOT NULL DEFAULT 'NONE',
 ADD benefit_review BOOLEAN NOT NULL DEFAULT FALSE,
 ADD CONSTRAINT ck_order_benefit CHECK ((promotion IS NULL)=(benefit_state='NONE')
 AND benefit_state IN ('NONE','HOLDING','HELD','REJECTED','RELEASING','RELEASED','REDEEMING','REDEEMED')),
 ADD INDEX ix_benefit_pending(benefit_state,updated_at,id);
CREATE TABLE order_benefit_inbox (
 event_id CHAR(36) PRIMARY KEY, aggregate_id VARCHAR(64) NOT NULL, event_type VARCHAR(40) NOT NULL,
 command_id CHAR(36) NOT NULL, digest CHAR(64) NOT NULL, envelope JSON NOT NULL, received_at DATETIME(6) NOT NULL,
 UNIQUE(aggregate_id,event_type)
) ENGINE=InnoDB DEFAULT CHARSET=ascii COLLATE=ascii_bin;
