START TRANSACTION;
SELECT id FROM trade_order WHERE id=@entity FOR UPDATE;
INSERT INTO search_outbox(entity_id,event_id,payload,due_at)
SELECT t.id, UUID(), JSON_OBJECT('orderNo',t.order_no,'ownerId',CAST(t.customer_id AS CHAR),
    'status',t.status,'createdAt',DATE_FORMAT(t.created_at,'%Y-%m-%dT%H:%i:%s.%fZ'),
    'names',(SELECT JSON_ARRAYAGG(l.name) FROM order_line l WHERE l.order_id=t.id)), UTC_TIMESTAMP(6)
FROM trade_order t WHERE t.id=@entity;
COMMIT;
