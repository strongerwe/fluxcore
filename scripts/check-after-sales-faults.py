"""只读复核隔离售后四笔单 SKU、单件、20 元订单，死信样本应尚未补投。"""
import argparse
import re
import subprocess

QUERY = """
START TRANSACTION WITH CONSISTENT SNAPSHOT, READ ONLY;
SELECT a.state, t.status, s.state, a.amount_cent, p.amount_cent,
       (a.refund_at IS NOT NULL), (a.restocked_at IS NOT NULL),
       (SELECT COUNT(*) FROM after_sale_action h WHERE h.case_id=a.id AND h.action='SALE_REVIEW'),
       (SELECT COUNT(*) FROM after_sale_action h WHERE h.case_id=a.id AND h.action='SALE_INSPECT'),
       (SELECT COUNT(*) FROM after_sale_outbox x WHERE x.case_no=a.case_no AND x.event_type='RefundPayment' AND x.status='SENT'),
       (SELECT COUNT(*) FROM after_sale_outbox x WHERE x.case_no=a.case_no AND x.event_type='RestockOrder' AND x.status='SENT'),
       (SELECT COUNT(*) FROM as13_payment.refund_ledger l WHERE l.order_no=t.order_no),
       (SELECT COUNT(*) FROM as13_payment.refund_ledger l WHERE l.case_no=a.case_no
           AND l.payment_no=p.payment_no AND l.amount_cent=p.amount_cent AND l.currency=p.currency),
       (SELECT COUNT(*) FROM as13_inventory.after_sale_restock i WHERE i.order_no=t.order_no AND i.case_no=a.case_no),
       (SELECT COUNT(*) FROM as13_inventory.stock_movement m WHERE m.source_id=a.case_no AND kind='RESTOCK'),
       (SELECT COALESCE(SUM(after_on_hand-before_on_hand),0) FROM as13_inventory.stock_movement
           WHERE source_id=a.case_no AND kind='RESTOCK'),
       (SELECT COUNT(*) FROM after_sale_inbox i WHERE i.case_no=a.case_no AND i.status='DONE'),
       (SELECT attempts FROM after_sale_outbox WHERE case_no=a.case_no AND event_type='RefundPayment')
FROM after_sale a JOIN trade_order t ON t.id=a.order_id AND a.guard_order_id=t.id
JOIN as13_payment.payment_ledger p ON p.order_no=t.order_no AND p.payment_no=a.payment_no
JOIN as13_inventory.reservation s ON s.order_id=t.order_no
WHERE a.order_no='{order}';
COMMIT;
"""


def check(scenario, order):
    if not re.fullmatch(r"FC[A-F0-9]{32}", order):
        raise ValueError("订单号无效")
    result = subprocess.run(
        ["docker", "exec", "-i", "fluxcore-fulfillment13-db", "sh", "-c",
         'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -uroot -NBr as13_order'],
        input=QUERY.format(order=order), text=True, capture_output=True, check=True)
    row = result.stdout.strip().split("\t")
    done = int(scenario != "dlq")
    expected = ["COMPLETED" if done else "REFUNDING", "PAID", "CONFIRMED"]
    expected += list(map(str, [2000, 2000, done, done, 1, int(scenario == "roles"), 1,
                              done, done, done, done, done, done, 2 * done]))
    if row[:-1] != expected or int(row[-1]) < (2 if scenario == "broker" else 1):
        raise SystemExit(f"{scenario} 核账不符，实际 {row}，预期前缀 {expected}")
    print(f"{scenario} {row[0]} 退款 {row[11]} 笔，回补 {row[15]} 件，退款命令尝试 {row[-1]} 次")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ("roles", "commit", "broker", "dlq"):
        parser.add_argument("--" + name, required=True)
    orders = vars(parser.parse_args())
    if len(set(orders.values())) != 4:
        parser.error("四个场景必须使用独立订单")
    for name, number in orders.items():
        check(name, number)
