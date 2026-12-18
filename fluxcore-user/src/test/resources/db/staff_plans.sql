CREATE TEMPORARY TABLE check_accounts LIKE staff_account;
CREATE TEMPORARY TABLE check_audits LIKE staff_audit;
INSERT INTO check_accounts(id,login,display_name,password_hash,created_at,updated_at)
WITH RECURSIVE seq(n) AS (SELECT 1 UNION ALL SELECT n+1 FROM seq WHERE n<1000)
SELECT n,CONCAT('sample_',n),'测试','invalid',UTC_TIMESTAMP(3),UTC_TIMESTAMP(3) FROM seq;
INSERT INTO check_audits(actor_id,target_id,action,before_state,after_state,trace_id,created_at)
WITH RECURSIVE seq(n) AS (SELECT 0 UNION ALL SELECT n+1 FROM seq WHERE n<9)
SELECT 1+MOD(a.id,50),a.id,IF(n=0,'CREATE','EDIT_PROFILE'),IF(n=0,NULL,JSON_OBJECT('rowVersion',n-1)),JSON_OBJECT('rowVersion',n),CONCAT('trace_',a.id,'_',n),UTC_TIMESTAMP(3)
FROM check_accounts a CROSS JOIN seq;
EXPLAIN ANALYZE SELECT id FROM check_accounts WHERE id=53;
EXPLAIN ANALYZE SELECT id FROM check_accounts WHERE login='sample_53';
EXPLAIN ANALYZE SELECT id,login FROM check_accounts ORDER BY id DESC LIMIT 20 OFFSET 800;
EXPLAIN ANALYZE SELECT action FROM check_audits WHERE target_id=53 ORDER BY created_at DESC,id DESC LIMIT 20;
EXPLAIN ANALYZE SELECT action FROM check_audits WHERE actor_id=4 ORDER BY created_at DESC,id DESC LIMIT 20;
EXPLAIN ANALYZE SELECT action FROM check_audits WHERE trace_id='trace_53_1';
SELECT COUNT(*) AS invalid_chains FROM (SELECT target_id FROM check_audits GROUP BY target_id HAVING COUNT(*)<>10 OR COUNT(DISTINCT after_state->>'$.rowVersion')<>10) c;
SELECT COUNT(*) FROM staff_account;
SELECT COUNT(*) FROM staff_audit;

-- 在同一只读快照内核验真实账号的版本链，不输出员工资料。
START TRANSACTION READ ONLY;
WITH events AS (
    SELECT target_id, action,
           CAST(before_state->>'$.rowVersion' AS SIGNED) AS prior_version,
           CAST(after_state->>'$.rowVersion' AS SIGNED) AS next_version,
           ROW_NUMBER() OVER (PARTITION BY target_id ORDER BY id) - 1 AS expected_version
    FROM staff_audit
), chains AS (
    SELECT target_id, COUNT(*) AS total, SUM(action='DISABLE') AS disabled_count,
           SUM(CASE WHEN next_version = expected_version AND
                  ((expected_version=0 AND action IN ('BOOTSTRAP','CREATE') AND prior_version IS NULL) OR
                   (expected_version>0 AND action NOT IN ('BOOTSTRAP','CREATE') AND prior_version=expected_version-1))
               THEN 0 ELSE 1 END) AS gaps
    FROM events GROUP BY target_id
)
SELECT COUNT(*) AS broken_chains FROM staff_account a LEFT JOIN chains c ON a.id=c.target_id
WHERE c.target_id IS NULL OR c.gaps<>0 OR c.total<>a.row_version+1 OR c.disabled_count<>a.session_version;
COMMIT;
