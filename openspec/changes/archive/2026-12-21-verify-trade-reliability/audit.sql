-- 仅用于本轮隔离夹具。指定 day3_order_test2 为当前库，在停止写入并排空队列后执行。
-- 单 SKU 初始 200 件，每件 22900 分，不包含人工调账。金额和余额假设不适用于日常库。
-- order_mismatch、orphans、unsent、conflicts、balance_delta 均应为零。
START TRANSACTION WITH CONSISTENT SNAPSHOT, READ ONLY;

-- orders
select status,stock_state,payment_state,coalesce(close_reason,'-'),count(*),sum(amount_cent)
  from trade_order group by 1,2,3,4;

-- ledger
select count(*),count(distinct order_no),sum(amount_cent)
  from day3_payment_test.payment_ledger;

-- stock
select on_hand,reserved,version
  from day3_inventory_test.stock;

-- movement
select kind,count(*),sum(after_on_hand-before_on_hand),sum(after_reserved-before_reserved)
  from day3_inventory_test.stock_movement group by kind;

-- order_mismatch
select count(*)
  from trade_order o
left join day3_payment_test.payment_order p on p.order_no=o.order_no
left join day3_payment_test.payment_ledger l on l.order_no=o.order_no
left join day3_inventory_test.reservation r on r.order_id=o.order_no
left join (
    select source_id, sum(kind='CONFIRM') c, sum(kind='RELEASE') x,
           sum(kind='RESERVE') v, sum(before_on_hand-after_on_hand) n
      from day3_inventory_test.stock_movement group by source_id
) m on m.source_id=o.order_no
where not coalesce((o.stock_state=r.state and o.stock_review=0 and (
(o.status='PAID' and o.stock_state='CONFIRMED' and o.payment_state='SUCCEEDED' and p.state='SUCCEEDED'
and o.payment_no=p.payment_no and p.payment_no=l.payment_no and o.amount_cent=l.amount_cent and p.amount_cent=l.amount_cent and l.currency='CNY' and v=1 and c=1 and x=0 and n*22900=l.amount_cent)
or (o.status='CLOSED' and o.payment_state='NONE' and p.order_no is null and l.order_no is null and
((o.stock_state='RELEASED' and v=1 and x=1 and c=0 and n=0) or (o.stock_state='REJECTED' and m.source_id is null))))),0);

-- orphans
select (select count(*) from day3_payment_test.payment_ledger l left join trade_order o using(order_no) where o.id is null)
     + (select count(*) from day3_payment_test.payment_order p left join trade_order o using(order_no) where o.id is null)
     + (select count(*) from day3_inventory_test.reservation r left join trade_order o on r.order_id=o.order_no where o.id is null)
     + (select count(*) from day3_inventory_test.stock_movement m left join trade_order o on m.source_id=o.order_no where o.id is null);

-- unsent
select (select count(*) from order_outbox where status<>'SENT')
     + (select count(*) from day3_inventory_test.inventory_delivery where status<>'SENT')
     + (select count(*) from day3_payment_test.payment_outbox where status<>'SENT');

-- conflicts
select (select count(*) from day3_order_test2.trade_message_conflict)
     + (select count(*) from day3_inventory_test.trade_message_conflict)
     + (select count(*) from day3_payment_test.trade_message_conflict);

-- balance_delta
select on_hand-200+(select sum(before_on_hand-after_on_hand)
  from day3_inventory_test.stock_movement),reserved from day3_inventory_test.stock;

COMMIT;
