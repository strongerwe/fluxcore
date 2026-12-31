-- 隔离环境。只读版本只查询，禁止给应用授予写权限。
SET SESSION lock_wait_timeout=5;
CREATE TABLE after_sale_recovery (
 id BIGINT AUTO_INCREMENT PRIMARY KEY,
 actor_id BIGINT NOT NULL, request_id CHAR(36) NOT NULL, request_digest BINARY(32) NOT NULL,
 case_no CHAR(34) NOT NULL, order_no CHAR(34) NOT NULL, case_version BIGINT NOT NULL,
 event_id CHAR(36) NOT NULL UNIQUE, event_digest BINARY(32) NOT NULL,
 stage VARCHAR(16) NOT NULL CHECK(stage IN ('REFUND','RESTOCK')),
 reason VARCHAR(32) NOT NULL CHECK(reason IN ('BROKER_RESTORED','ROUTE_REPAIRED')),
 old_attempts INT NOT NULL CHECK(old_attempts>=6),
 trace_id VARCHAR(64) NOT NULL, accepted_at DATETIME(6) NOT NULL,
 UNIQUE(actor_id,request_id), INDEX ix_case(case_no,id), INDEX ix_order(order_no,id), INDEX ix_stage(stage,id)
) ENGINE=InnoDB DEFAULT CHARSET=ascii COLLATE=ascii_bin;
ALTER TABLE after_sale ADD INDEX ix_ops_age(state,updated_at,id);
