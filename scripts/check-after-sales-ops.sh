#!/bin/bash
set -euo pipefail
export MYSQL_ROOT_PASSWORD=$(openssl rand -hex 24)
export OPS_DB_PASSWORD=$(openssl rand -hex 24)
cid=$(docker run --pull never -d -p 127.0.0.1::3306 -e MYSQL_ROOT_PASSWORD mysql:8.4)
trap 'docker stop "$cid" >/dev/null' EXIT
sql(){ docker exec -i "$cid" sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -uroot -N "$@"' sh "$@"; }
for i in {1..65};do
 if echo 'SELECT 1'|sql >/dev/null 2>&1 && docker exec "$cid" mysqladmin -h127.0.0.1 ping >/dev/null 2>&1;then break;fi
 sleep 1
done
export OPS_PORT=$(docker port "$cid" 3306/tcp|cut -d: -f2)
for svc in order inventory payment;do
 echo "CREATE DATABASE ops_$svc; CREATE USER 'ops_$svc'@'%' IDENTIFIED BY '$OPS_DB_PASSWORD'; GRANT SELECT ON ops_$svc.* TO 'ops_$svc'@'%';"|sql
 cat fluxcore-$svc/src/main/resources/db/migration/V*.sql|sql ops_$svc
 echo "$svc migrated"
done
sql ops_order <<'SQL'
SET @o=CONCAT('FC',REPEAT('A',32)),@p=CONCAT('PM',REPEAT('B',32)),@s=CONCAT('AS',REPEAT('C',32));
INSERT INTO trade_order(order_no,preview_id,customer_id,source,shipping,amount_cent,status,created_at,updated_at) VALUES(@o,UUID(),1,'DIRECT','{}',100,'CREATING',NOW(),NOW());
INSERT INTO after_sale(case_no,order_id,order_no,payment_no,customer_id,amount_cent,currency,type,state,reason,created_at,updated_at)
SELECT CONCAT('AS',REPEAT('D',32)),1,@o,@p,1,100,'CNY','REFUND_ONLY','WITHDRAWN','TEST',NOW(),NOW()
UNION ALL SELECT @s,1,@o,@p,1,100,'CNY','REFUND_ONLY','REFUNDING','TEST',NOW(),NOW()-INTERVAL 121 SECOND;
INSERT INTO after_sale(case_no,order_id,order_no,payment_no,customer_id,amount_cent,currency,type,state,reason,created_at,updated_at)
WITH RECURSIVE seq(n) AS (SELECT 1 UNION ALL SELECT n+1 FROM seq WHERE n<19)
SELECT CONCAT('AS',LPAD(n,32,'0')),1,@o,@p,1,100,'CNY','REFUND_ONLY','WITHDRAWN','TEST',NOW(),NOW() FROM seq;
EXPLAIN SELECT id FROM after_sale WHERE order_no=@o ORDER BY id DESC LIMIT 21;
EXPLAIN SELECT id FROM after_sale WHERE state='REFUNDING' AND updated_at<NOW()-INTERVAL 120 SECOND;
SET @e=UUID();
INSERT INTO after_sale_outbox(event_id,case_no,event_type,command_id,digest,trace_id,envelope,due_at,created_at)
VALUES(@e,@s,'RefundPayment',@e,UNHEX(SHA2('test',256)),'test',JSON_OBJECT('aggregateId',@s,'eventType','RefundPayment','commandId',@e,'eventId',@e),NOW(),NOW());
SQL
mvn -o -q -pl fluxcore-order,fluxcore-inventory,fluxcore-payment -am test -Dtest='*OpsDatabaseTest' -Dsurefire.failIfNoSpecifiedTests=false
echo 'SELECT count(*) FROM after_sale_recovery; SELECT count(*) FROM after_sale_outbox WHERE attempts=0;'|sql ops_order
