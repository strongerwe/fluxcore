-- Run in fluxcore_product. Session-local copy only.
CREATE TEMPORARY TABLE probe_events LIKE search_outbox;
SET SESSION cte_max_recursion_depth=100001;
INSERT INTO probe_events(entity_id,event_id,payload,status,due_at)
WITH RECURSIVE series AS (
    SELECT 1 n UNION ALL SELECT n+1 FROM series WHERE n<100000
)
SELECT MOD(n-1,10000)+1, UUID(), JSON_OBJECT('id',n),
       CASE WHEN n%1000=0 THEN 'PENDING' WHEN n%999=0 THEN 'SENDING' ELSE 'SENT' END,
       UTC_TIMESTAMP(6) FROM series;
SELECT COUNT(*),COUNT(DISTINCT entity_id) FROM probe_events;
EXPLAIN ANALYZE SELECT id,event_id,payload,attempts FROM probe_events
WHERE status IN ('PENDING','SENDING') AND due_at<=UTC_TIMESTAMP(6)
ORDER BY due_at,id LIMIT 1 FOR UPDATE SKIP LOCKED;
EXPLAIN ANALYZE SELECT id FROM probe_events WHERE entity_id=5555 ORDER BY id DESC LIMIT 1;
