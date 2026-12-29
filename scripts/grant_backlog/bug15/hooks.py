# Inserted in the isolated load driver after its API helpers.
orderdb = "day3_order_test2"
stockdb = "day3_inventory_test"
intents = []


def intend(i, q):
    key = q["previewId"]
    assert str(uuid.UUID(key)) == key
    intents.append((i, key))
    write("intent.jsonl", [time.time(), i, key])


def check_result(i, key):
    r = buyers[i].get(gw + "order-previews/" + key + "/result", timeout=6)
    if r.status_code == 404:
        return None
    r.raise_for_status()
    return r.json()["data"]["orderNo"]


def ledger():
    data = sql(
        """select count(*),count(distinct t.preview_id),sum(t.amount_cent=22900 and t.status='PENDING_PAYMENT' and t.stock_state='RESERVED' and r.state='RESERVED')
      from trade_order t left join day3_inventory_test.reservation r on r.order_id=t.order_no;
    select count(*) from order_outbox where event_type='ReserveInventory';
    select count(distinct order_no) from order_inbox;
    select count(*) from day3_inventory_test.stock_movement where kind='RESERVE';
    select reserved from day3_inventory_test.stock where sku_id=31;
    select count(*) from trade_message_conflict;
    select count(*) from day3_inventory_test.trade_message_conflict;""",
        orderdb,
    )
    write("ledger.jsonl", [time.time(), data])
    return data.split()


def verify_orders(expected):
    total = expected + (0 if m.name.startswith("T") else 2)
    for _ in range(2):
        values = ledger()
        assert values == list(
            map(str, [total, total, expected, total, total, total, expected, 0, 0])
        ), values
        time.sleep(1)


def recover():
    end = clock() + 180
    last = None
    while clock() < end:
        counts = ledger()
        state = db("""select state,count(*) from claim group by state;
        select status,count(*) from marketing_outbox group by status;
        select count(*),count(distinct claim_id) from benefit;
        select count(*) from trade_message_conflict;""")
        orders_now = sql("select preview_id,order_no,status from trade_order", orderdb)
        write("failure.jsonl", [time.time(), state, orders_now])
        current = (counts, state, orders_now)
        if (
            current == last
            and "QUEUED" not in state
            and "PENDING" not in state
            and all(
                x.split()[-1] in ("CLOSED", "PENDING_PAYMENT")
                for x in orders_now.splitlines()
            )
        ):
            break
        last = current
        time.sleep(1)
    for i, key in intents:
        if clock() >= end:
            break
        write("lookups.jsonl", [key, check_result(i, key)])


if m.name.startswith("T"):
    cid = (m / "container").read_text().strip()
    assert cmd("docker", "inspect", "-f", "{{.HostConfig.AutoRemove}}", cid) == "false"
    assert "/var/lib/mysql" in cmd(
        "docker", "inspect", "-f", "{{range .Mounts}}{{.Destination}}{{end}}", cid
    )
    print("retention ready")
    q, _ = api(0, "order-previews", quotes[0], "POST")
    intend(0, q)
    key = q["previewId"]
    assert check_result(0, key) is None
    print("unresolved lookup preserved")
    buyers[0].post(gw + "orders", json=dict(previewId=key), timeout=6).close()
    halt.set()
    for _ in range(20):
        no = check_result(0, key)
        if no:
            break
        time.sleep(0.5)
    assert no
    orderstate(0, no, "PENDING_PAYMENT")
    assert (
        sql("select order_no from trade_order where preview_id='" + key + "'", orderdb)
        == no
    )
    verify_orders(1)
    mq(True)
    print("one POST verified by buyer and ledger twice")
    (m / "drill.ok").touch()
    sys.exit(0)

monitor_stop = threading.Event()
busy = threading.Lock()


def schedule(pool, jobs, sec):
    single = m.name[0] in "BD"
    if single and not busy.acquire(blocking=False):
        write("sampler.jsonl", [sec, clock() - zero, None, "skipped"])
        return

    def collect():
        begin = clock() - zero
        status = "error"
        try:
            mq()
            status = "ok"
        except Exception:
            halt.set()
            raise
        finally:
            write("sampler.jsonl", [sec, begin, clock() - zero, status])
            if single:
                busy.release()

    jobs.append(pool.submit(collect))


def resource_sample():
    ids = [
        (m / f).read_text().strip() for f in ("container", "broker", "redis", "namesrv")
    ]
    while not monitor_stop.is_set():
        begin = clock()
        try:
            top = cmd("ps", "-axo", "pcpu=,rss=,comm=")
            host = [
                row.split(None, 2)
                for row in top.splitlines()
                if len(row.split(None, 2)) == 3
            ]
            java = [r for r in host if r[2].endswith("java")]
            stats = cmd(
                "docker",
                "stats",
                "--no-stream",
                "--format",
                "{{.Name}} {{.CPUPerc}} {{.MemUsage}}",
                *ids,
                timeout=10,
            )
            write(
                "resources.jsonl",
                [
                    time.time(),
                    sum(float(r[0]) for r in host),
                    sum(int(r[1]) for r in host),
                    sum(float(r[0]) for r in java),
                    sum(int(r[1]) for r in java),
                    stats,
                    clock() - begin,
                ],
            )
        except Exception as exc:
            write("resources.jsonl", [time.time(), type(exc).__name__])
        monitor_stop.wait(max(0, 5 - (clock() - begin)))


def sql_times():
    data = sql("""SELECT case when lower(digest_text) like '%product_spu%' then 'header' else 'sku' end,
    count_star,sum_timer_wait,max_timer_wait,sum_lock_time
    FROM performance_schema.events_statements_summary_by_digest
    WHERE schema_name=database() and digest_text like 'SELECT%' and (lower(digest_text) like '%product_sku%' or lower(digest_text) like '%product_spu%')""")
    write("sql.jsonl", [time.time(), data])


def start_monitor():
    assert not list(m.glob("sampler.jsonl"))
    print(
        sql(
            "explain select id,specs,price_cent from product_sku where spu_id=21 and enabled=1 order by id"
        )
    )
    print(
        sql(
            """explain select p.id,p.name,c.name,b.name from product_spu p join category c on c.id=p.category_id and c.enabled=1 join brand b on b.id=p.brand_id and b.enabled=1 where p.status='ONLINE' and exists (select 1 from product_sku k where k.spu_id=p.id and k.enabled=1) and p.id=21"""
        )
    )
    threading.Thread(target=resource_sample, daemon=True).start()
