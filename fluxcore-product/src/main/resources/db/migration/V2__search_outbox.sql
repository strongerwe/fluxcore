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

CREATE TRIGGER search_product AFTER INSERT ON product_audit FOR EACH ROW
INSERT INTO search_outbox(entity_id,event_id,payload,due_at)
SELECT p.id, UUID(), JSON_OBJECT('id',CAST(p.id AS CHAR),'name',p.name,
    'brandId',CAST(p.brand_id AS CHAR),'categoryId',CAST(p.category_id AS CHAR),
    'visible',IF(p.status='ONLINE' AND MIN(s.price_cent) IS NOT NULL,1,0),
    'minPriceCent',COALESCE(MIN(s.price_cent),0)), UTC_TIMESTAMP(6)
FROM product_spu p LEFT JOIN product_sku s ON s.spu_id=p.id AND s.enabled=1
WHERE NEW.target_type='SPU' AND p.id=NEW.target_id GROUP BY p.id;
