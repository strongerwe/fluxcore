START TRANSACTION;
SELECT id FROM product_spu WHERE id=@entity FOR UPDATE;
INSERT INTO search_outbox(entity_id,event_id,payload,due_at)
SELECT p.id, UUID(), JSON_OBJECT('id',CAST(p.id AS CHAR),'name',p.name,
    'brandId',CAST(p.brand_id AS CHAR),'categoryId',CAST(p.category_id AS CHAR),
    'visible',IF(p.status='ONLINE' AND MIN(s.price_cent) IS NOT NULL,1,0),
    'minPriceCent',COALESCE(MIN(s.price_cent),0)), UTC_TIMESTAMP(6)
FROM product_spu p LEFT JOIN product_sku s ON s.spu_id=p.id AND s.enabled=1
WHERE p.id=@entity GROUP BY p.id;
COMMIT;
