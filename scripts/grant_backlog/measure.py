from smoke import *
from datetime import datetime, timezone
import math

clock = time.monotonic


def db(q):
    return sql(q, mk)


def pause(t):
    time.sleep(max(0, t - clock()))


def one(q):
    return db("SELECT " + q)


def write(file, row):
    with (m / file).open("a") as out:
        print(json.dumps(row), file=out)


def backlog(n):
    # Common due time for every batch, independent of Docker invocation latency.
    t = int(one("unix_timestamp()")) + 110
    for j in range(n // 100):
        db(f"""START TRANSACTION;
SET @due=from_unixtime({t}); SET @t=@due-interval 300 second; SET @k=uuid();
INSERT INTO campaign(id,kind,title,stage,start_at,end_at,quota,queued,issued,rule_version,creator_id,editor_id,created_at,updated_at,product_id,sku_id,sale_cent)
 VALUES(@k,'FLASH','backlog','STOPPED',@t-interval 1 day,@t+interval 1 day,100,100,0,1,1,1,@t,@t,21,31,15900);
INSERT INTO claim(id,campaign_id,customer_id,state,token,epoch,trace_id,accepted_at)
 WITH RECURSIVE seq(i) AS (SELECT 1 UNION ALL SELECT i+1 FROM seq WHERE i<100)
 SELECT uuid(),@k,i+50000,'QUEUED',uuid(),1,uuid(),@t FROM seq;
INSERT INTO marketing_outbox(event_id,aggregate_id,event_type,envelope,status,attempts,due_at,created_at)
 SELECT id,id,'GrantBenefit',json_object('eventId',id,'eventType','GrantBenefit','aggregateId',id,'aggregateVersion',1,'schemaVersion',1,'traceId',trace_id,'occurredAt',date_format(accepted_at,'%Y-%m-%dT%H:%i:%sZ'),'payload',json_object('claimId',id,'campaignId',@k,'customerId',cast(customer_id as char))),
 'PENDING',0,@due,accepted_at FROM claim WHERE campaign_id=@k;
COMMIT;""")
    assert one("count(*) from claim where state='QUEUED'") == str(n)
    return t


def mq(check=False):
    broker = (m / "broker").read_text()
    for group, topic in [
        ("fc_marketing_grant_v1_c", "fc_marketing_grant_v1"),
        ("fc_marketing_order_v1", "fc_order_benefit_cmd_v1"),
    ]:
        data = cmd(
            "docker",
            "exec",
            broker,
            "sh",
            "mqadmin",
            "consumerProgress",
            "-n",
            "127.0.0.1:9876",
            "-g",
            group,
        )
        rows = [l.split()[2:7] for l in data.splitlines() if l.startswith(topic + " ")]
        write(
            "queues.jsonl",
            [
                time.time(),
                group,
                rows,
                [l for l in data.splitlines() if l.startswith(("%RETRY%", "%DLQ%"))],
            ],
        )
        if check:
            assert len(rows) == 2 and all(r[3:] == ["0", "0"] for r in rows), rows
            status = cmd(
                "docker",
                "exec",
                broker,
                "sh",
                "-ec",
                """sh mqadmin consumerStatus -n 127.0.0.1:9876 -g "$1" | while read i id v f;do if [ "$i" = 1 ];then grep ProcessQueueInfo "$f";fi;done""",
                "sh",
                group,
            )
            assert (
                len([l for l in status.splitlines() if l.startswith(topic + " ")]) == 2
            )


def sample():
    out = {}
    for port in (29085, 29087, 29084):
        for k in ("acquire", "pending", "timeout"):
            r = client().get(
                f"http://127.0.0.1:{port}/actuator/metrics/hikaricp.connections." + k
            )
            if r.ok:
                out[str(port) + k] = [x["value"] for x in r.json()["measurements"]]
    out["locks"] = db("show global status like 'Innodb_row_lock%'")
    write("pool.jsonl", [time.time(), out])


def snapshots(t, n):
    lines = (m / "marketing.log").read_text().splitlines()
    assert not any(
        "grant audit" in l
        and any(k in l for k in ["STALE", "CHECK_FAILED", "incompatible"])
        for l in lines
    )
    snaps = []
    for l in lines:
        if "grant audit cycle elapsedMs=" in l:
            assert int(l.split("elapsedMs=")[1].split()[0]) <= 3000
        if "grant audit global sampledAt=" not in l:
            continue
        s = dict(x.split("=") for x in l.split("sampledAt=")[1].split()[1:] if "=" in x)
        ts = (
            datetime.fromisoformat(l.split("sampledAt=")[1].split()[0])
            .replace(tzinfo=timezone.utc)
            .timestamp()
        )
        if t - 90 <= ts < t:
            for k in ("queuedCount", "overdueCount"):
                assert int(s[k]) == n
            for k in ("oldestQueuedSeconds", "oldestOverdueSeconds"):
                assert abs(int(s[k]) - (ts - t + 300)) <= 1
            snaps.append(int(s["elapsedMs"]))
        write("snapshots.jsonl", [ts, s])
    if m.name.startswith("C"):
        assert len(snaps) >= 2
    else:
        assert not snaps
    return snaps
