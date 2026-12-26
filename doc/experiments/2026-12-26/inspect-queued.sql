-- 在营销库的只读会话中先设置 @campaign_id 为待核查活动 ID。
-- 取该活动最早的 50 条排队领取，包括没有发件记录的领取。
SELECT c.id AS claim_id, c.accepted_at,
       TIMESTAMPDIFF(SECOND, c.accepted_at, UTC_TIMESTAMP(6)) AS queued_seconds,
       o.status AS send_status, i.event_id IS NOT NULL AS has_inbox,
       b.id IS NOT NULL AS has_benefit,
       o.event_id IS NULL AS missing_outbox
FROM claim c
LEFT JOIN marketing_outbox o ON o.aggregate_id = c.id AND o.event_type = 'GrantBenefit'
LEFT JOIN marketing_inbox i ON i.aggregate_id = c.id AND i.event_type = 'GrantBenefit'
LEFT JOIN benefit b ON b.claim_id = c.id
WHERE c.campaign_id = @campaign_id AND c.state = 'QUEUED'
ORDER BY c.accepted_at, c.id
LIMIT 50;
