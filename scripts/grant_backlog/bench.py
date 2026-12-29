from measure import *


n = 100 if m.name.startswith("C0") else 1000
ids = (m / "ids").read_text().splitlines()
for attempt in range(45):
    if one("count(*) from campaign where gate='READY' and stage='PUBLISHED'") == "220":
        break
    time.sleep(1)
else:
    raise RuntimeError("campaign preparation timeout")
print("checking assignments")
deadline = clock() + 60
while True:
    try:
        mq(True)
        break
    except (AssertionError, sp.CalledProcessError):
        if clock() >= deadline:
            raise
        print("waiting for consumer progress and assignments")
        time.sleep(2)
plan = db(
    "EXPLAIN SELECT accepted_at,id FROM claim WHERE state='QUEUED' AND accepted_at<utc_timestamp()-interval 120 second ORDER BY accepted_at,id LIMIT 50; SELECT VERSION(),@@time_zone,@@character_set_database,@@collation_database"
)
print(plan)
with cf.ThreadPoolExecutor(2) as pool:
    buyers = list(pool.map(login, range(16)))
quotes = [address(b) for b in buyers[:12]]
orders = []
halt = threading.Event()
rows = []


def api(i, path, body=None, method="GET"):
    s = client()
    s.headers.update(buyers[i].headers)
    r = s.request(method, gw + path, json=body, timeout=6)
    if not r.ok:
        halt.set()
        raise RuntimeError(
            (path, r.status_code, r.json().get("code"), r.headers.get("X-Trace-Id"))
        )
    return r.json()["data"], r.headers.get("X-Trace-Id")


def orderstate(i, no, target):
    for _ in range(80):
        order, _ = api(i, "orders/" + no)
        if order["status"] == target:
            assert order["amountCent"] == 22900
            return
        time.sleep(0.25)
    raise RuntimeError("order unresolved")


def record(kind, t, trace, key=None):
    row = [kind, t - zero, round((clock() - t) * 1000, 3), trace, key]
    rows.append(row)
    write("http.jsonl", row)


def work(j, k):
    try:
        if halt.is_set():
            return
        begin = clock()
        if k < 3:
            i = (j % 4) * 3 + k
            q, tr = api(i, "order-previews", quotes[i], "POST")
            assert q["amountCent"] == 22900
            record("preview", begin, tr)
            if k == 0 and not halt.is_set():
                begin = clock()
                data, tr = api(i, "orders", dict(previewId=q["previewId"]), "POST")
                no = data["orderNo"]
                orders.append((i, no))
                orderstate(i, no, "PENDING_PAYMENT")
                record("order", begin, tr, no)
        else:
            key = ids[j * 2 + k - 3]
            result, tr = api(
                12 + k - 3, "marketing/campaigns/" + key + "/claim", None, "POST"
            )
            assert result["state"] in ("QUEUED", "GRANTED")
            record("claim", begin, tr, key)
    except Exception:
        halt.set()
        raise


def cancel(pair):
    i, no = pair
    api(i, "orders/" + no + "/cancel", None, "POST")
    orderstate(i, no, "CLOSED")


zero = clock()
with cf.ThreadPoolExecutor(12) as pool:
    for j in range(-2, 0):
        list(pool.map(lambda k: work(j, k), range(5)))
    list(pool.map(cancel, orders))
time.sleep(3)
assert one("count(*) from claim where state='QUEUED'") == "0"
rows.clear()
orders.clear()
t = backlog(n)
a = clock()
now = float(one("UNIX_TIMESTAMP(UTC_TIMESTAMP(6))"))
zero = (a + clock()) / 2 + t - now
assert zero - clock() >= 90 and abs(t - time.time() - (zero - clock())) < 1
print("release", t, "skew", time.time() - now, "n", n)


def queue():
    return one(
        "count(*),coalesce(max(timestampdiff(second,accepted_at,utc_timestamp())),0) from claim where state='QUEUED' and customer_id between 50001 and 50100"
    )


for wait in range(90, 0, -10):
    pause(zero - wait)
    count, age = map(int, queue().split())
    assert count == n and abs(age - (300 - wait)) <= 1, (count, age)
    write("stable.jsonl", [wait, count, age])
print("stable passed")
print(
    db(
        "EXPLAIN SELECT count(*),min(accepted_at) FROM claim WHERE state='QUEUED'; EXPLAIN SELECT accepted_at,id FROM claim WHERE state='QUEUED' AND accepted_at<utc_timestamp()-interval 120 second ORDER BY accepted_at,id LIMIT 50"
    )
)
assert one("count(*) from marketing_outbox where status='PENDING'") == str(n)
assert one("count(*) from claim where state='QUEUED'") == str(n)
assert not any(
    "incompatible" in l or "CHECK_FAILED" in l
    for l in (m / "marketing.log").read_text().splitlines()
    if "grant audit" in l
)
sample()


def observe():
    try:
        last = n
        moved = 0
        for sec in range(181):
            pause(zero + sec)
            if halt.is_set():
                return
            count, age = map(int, queue().split())
            write("drain.jsonl", [sec, clock() - zero, count, age])
            if count < last:
                moved = sec
            if not count:
                return
            if sec - moved >= 30 or sec == 180:
                raise RuntimeError("drain stalled")
            last = count
    except Exception:
        halt.set()
        raise


def metrics():
    for sec in range(0, 61, 5):
        pause(zero + sec)
        if halt.is_set():
            break
        sample()


try:
    with cf.ThreadPoolExecutor(30) as pool:
        jobs = [pool.submit(observe), pool.submit(metrics)]
        for j in range(60):
            pause(zero + j)
            if halt.is_set():
                break
            if j % 5 == 0:
                jobs.append(pool.submit(mq))
            jobs.extend(pool.submit(work, j, k) for k in range(5))
        for job in cf.as_completed(jobs):
            job.result()
except Exception:
    # The executor has joined all clients. Keep a read-only snapshot before teardown.
    halt.set()
    try:
        for _ in range(30):
            states = db("""
                select 'claims',state,count(*) from claim group by state;
                select 'outbox',status,count(*) from marketing_outbox group by status;
                select 'benefits',count(*),count(distinct claim_id) from benefit;
                select 'orders',status,count(*) from day3_order_test2.trade_order group by status;
                select 'stock',on_hand,reserved from day3_inventory_test.stock where sku_id=31;
            """)
            write("interrupted.jsonl", [clock() - zero, states])
            if (
                one("count(*) from claim where state='QUEUED'") == "0"
                and sql(
                    "select count(*) from trade_order where status not in ('CLOSED','PENDING_PAYMENT')",
                    "day3_order_test2",
                )
                == "0"
            ):
                break
            time.sleep(1)
        mq()
    except Exception as diagnostic:
        print("partial diagnostics", type(diagnostic).__name__)
    raise
print("load complete", len(rows))
assert len(rows) == 360 and len(orders) == 60
while True:
    try:
        mq(True)
        break
    except AssertionError as error:
        print("pending progress", clock() - zero, str(error)[:100])
        if clock() - zero >= 180:
            raise
        time.sleep(1)
print("caught up", clock() - zero)


def audit():
    return db(
        """select count(*),count(distinct b.id),count(distinct c.id),
 sum(b.customer_id=c.customer_id and b.campaign_id=c.campaign_id and o.status='SENT' and i.aggregate_id=c.id and c.state='GRANTED')
 from claim c join benefit b on b.claim_id=c.id join marketing_outbox o on o.aggregate_id=c.id join marketing_inbox i on i.event_id=o.event_id;
 select count(*) from campaign where queued<>0 or issued>quota or (title='backlog' and issued<>100);
 select count(*) from trade_message_conflict;
 select count(*) from day3_order_test2.trade_message_conflict;"""
    )


for _ in range(2):
    check = audit()
    print("audit", clock() - zero, check)
    assert list(map(int, check.split())) == [10124 + n] * 4 + [0, 0, 0]
    time.sleep(1)
orderdb = "day3_order_test2"
assert (
    sql(
        "select count(*) from trade_order where status='PENDING_PAYMENT' and amount_cent=22900 and stock_state='RESERVED'",
        orderdb,
    )
    == "60"
)
assert sql("select reserved from stock where sku_id=31", "day3_inventory_test") == "60"
data = db(
    "select c.campaign_id,unix_timestamp(b.issued_at),timestampdiff(microsecond,c.accepted_at,b.issued_at) from claim c join benefit b on b.claim_id=c.id where c.customer_id<=100000"
)
old = []
new = {}
for line in data.splitlines():
    key, issued, elapsed = line.split()
    if key not in ids:
        old.append(float(issued) - t)
    else:
        new[key] = int(elapsed) / 1000
assert len(new) == 124
assert len(old) == n and min(old) >= 0 and max(old) <= 180
write("issued.jsonl", sorted(old))
drain = max(old)
lat = {kind: [] for kind in ["preview", "order", "claim"]}
for kind, when, ms, tr, key in rows:
    lat[kind].append((when, new[key] if kind == "claim" else ms))
write("latency.jsonl", lat)
for _ in range(35):
    if not m.name.startswith("C") or any(
        "queuedCount=0 " in l
        and l.split("sampledAt=")[1].split()[0]
        > datetime.fromtimestamp(t + drain, timezone.utc)
        .replace(tzinfo=None)
        .isoformat()
        for l in (m / "marketing.log").read_text().splitlines()
        if "grant audit global sampledAt=" in l
    ):
        break
    time.sleep(1)
else:
    raise RuntimeError("no fresh empty snapshot")
snaps = snapshots(t, n)
with cf.ThreadPoolExecutor(4) as pool:
    list(pool.map(cancel, orders))
for _ in range(30):
    if sql(
        "select on_hand,reserved from stock where sku_id=31", "day3_inventory_test"
    ).split() == ["5000", "0"]:
        break
    time.sleep(0.5)
else:
    raise RuntimeError("inventory")


def pct(xs, p):
    return round(sorted(xs)[math.ceil(len(xs) * p) - 1], 3) if xs else None


result = {
    "group": m.name,
    "drain": [pct(old, p) for p in (0.5, 0.95, 1)],
    "snap": snaps,
}
for kind, pairs in lat.items():
    for key, values in [
        (kind, [v for _, v in pairs]),
        (kind + "Overlap", [v for w, v in pairs if 0 <= w < drain]),
    ]:
        result[key] = [len(values), *[pct(values, p) for p in (0.95, 0.99, 1)]]
print(result)
(m / "result.json").write_text(json.dumps(result))
