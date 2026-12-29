"""Read the retained D2 database only. Do not launch application processes."""

import json, subprocess as sp, re, time
from pathlib import Path
from evidence import LAB, OUT, load


def check():
    d = LAB / "D2"
    cid = (d / "container").read_text().strip()
    assert re.fullmatch("[a-f0-9]{64}", cid)

    def docker(*args):
        return sp.check_output(["docker", *args, cid], text=True).strip()

    assert sp.check_output(
        ["docker", "context", "inspect", "--format", "{{.Endpoints.docker.Host}}"],
        text=True,
    ).startswith("unix://")
    assert (
        docker("inspect", "-f", "{{.Name}} {{.State.Status}}")
        == "/fluxcore-bug15-d2-v1-check exited"
    )
    outcomes = dict(load(d, "lookups"))
    assert len(outcomes) == len(load(d, "intent")) == 38
    (absent,) = [key for key, no in outcomes.items() if no is None]
    assert re.fullmatch("[a-f0-9-]{36}", absent)
    query = f"""START TRANSACTION READ ONLY;
    SELECT count(*),sum(order_no is null) FROM order_preview WHERE preview_id='{absent}';
    SELECT count(*) FROM trade_order WHERE preview_id='{absent}';
    SELECT count(*),count(distinct o.preview_id),sum(o.amount_cent=22900),sum(o.status='PENDING_PAYMENT' and r.state='RESERVED'),sum(o.status='CLOSED' and r.state='RELEASED')
    FROM trade_order o JOIN order_preview p ON p.preview_id=o.preview_id AND p.customer_id=o.customer_id AND p.order_no=o.order_no
    JOIN day3_inventory_test.reservation r ON r.order_id=o.order_no
    JOIN day3_inventory_test.stock_movement m ON m.source_id=o.order_no AND m.kind='RESERVE' AND m.sku_id=31
    JOIN order_outbox x ON x.order_no=o.order_no AND x.event_type='ReserveInventory'
    JOIN day3_inventory_test.command_receipt j ON j.command_id=x.event_id AND j.order_id=o.order_no
    JOIN day3_inventory_test.inventory_outbox i ON i.aggregate_id=o.order_no AND i.event_type='InventoryReserved'
    JOIN order_inbox y ON y.event_id=i.event_id AND y.order_no=o.order_no;
    SELECT count(*), count(distinct c.id),count(distinct b.id),sum(c.state='GRANTED' and o.status='SENT' and b.customer_id=c.customer_id and b.campaign_id=c.campaign_id)
    FROM day3_marketing_test.claim c JOIN day3_marketing_test.marketing_outbox o ON o.aggregate_id=c.id
    JOIN day3_marketing_test.marketing_inbox i ON i.event_id=o.event_id AND i.aggregate_id=c.id
    JOIN day3_marketing_test.benefit b ON b.claim_id=c.id;
    SELECT count(*) FROM day3_marketing_test.campaign WHERE queued<>0 or issued>quota or (title='backlog' and issued<>100);
    SELECT on_hand,reserved FROM day3_inventory_test.stock WHERE sku_id=31;
    COMMIT;"""

    def sql():
        return sp.check_output(
            [
                "docker",
                "exec",
                "-i",
                cid,
                "sh",
                "-c",
                'export MYSQL_PWD="$MYSQL_ROOT_PASSWORD";exec mysql -h127.0.0.1 -uroot -NBr day3_order_test2',
            ],
            input=query,
            text=True,
            stderr=sp.PIPE,
            timeout=15,
        ).strip()

    docker("start")
    try:
        for _ in range(45):
            try:
                facts = sql()
                break
            except sp.CalledProcessError as exc:
                if "ERROR 2003" not in exc.stderr:
                    raise
                time.sleep(1)
        else:
            raise RuntimeError("database unavailable")
        time.sleep(1)
        assert sql() == facts
        print(facts)
        assert list(map(int, facts.split())) == [
            1,
            1,
            0,
            37,
            37,
            37,
            35,
            2,
            11082,
            11082,
            11082,
            11082,
            0,
            5000,
            35,
        ]
        (OUT / "retained.json").write_text(
            json.dumps(
                dict(
                    checks=2,
                    unbound_preview=1,
                    orders_for_failed_submit=0,
                    matched_orders=37,
                    pending=35,
                    closed=2,
                    grants=11082,
                    quota_errors=0,
                    on_hand=5000,
                    reserved=35,
                ),
                indent=2,
            )
            + "\n"
        )
    finally:
        docker("stop", "-t", "30")


if __name__ == "__main__":
    if not __debug__:
        raise SystemExit("assertions required")
    check()
