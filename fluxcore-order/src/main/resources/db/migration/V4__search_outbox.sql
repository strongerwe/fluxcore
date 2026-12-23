CREATE TABLE search_outbox (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    entity_id BIGINT NOT NULL,
    event_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL UNIQUE,
    payload JSON NOT NULL,
    status VARCHAR(12) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING','SENDING','SENT','DEAD')),
    attempts INT NOT NULL DEFAULT 0 CHECK (attempts >= 0),
    due_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    lease_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    INDEX ix_due (status,due_at,id),
    INDEX ix_entity_revision (entity_id,id)
) ENGINE=InnoDB;

CREATE TRIGGER search_order_created AFTER INSERT ON order_outbox FOR EACH ROW
INSERT INTO search_outbox(entity_id,event_id,payload,due_at)
SELECT t.id, UUID(), JSON_OBJECT('orderNo',t.order_no,'ownerId',CAST(t.customer_id AS CHAR),
    'status',t.status,'createdAt',DATE_FORMAT(t.created_at,'%Y-%m-%dT%H:%i:%s.%fZ'),
    'names',(SELECT JSON_ARRAYAGG(l.name) FROM order_line l WHERE l.order_id=t.id)), UTC_TIMESTAMP(6)
FROM trade_order t WHERE NEW.event_type='ReserveInventory' AND t.order_no=NEW.order_no;

CREATE TRIGGER search_order_changed AFTER UPDATE ON trade_order FOR EACH ROW
INSERT INTO search_outbox(entity_id,event_id,payload,due_at)
SELECT NEW.id, UUID(), JSON_OBJECT('orderNo',NEW.order_no,'ownerId',CAST(NEW.customer_id AS CHAR),
    'status',NEW.status,'createdAt',DATE_FORMAT(NEW.created_at,'%Y-%m-%dT%H:%i:%s.%fZ'),
    'names',(SELECT JSON_ARRAYAGG(l.name) FROM order_line l WHERE l.order_id=NEW.id)), UTC_TIMESTAMP(6)
FROM DUAL WHERE NEW.status<>OLD.status;
