"""Export a bounded, anonymous view of successful and interrupted trials."""

import csv, json, math, re, subprocess
from pathlib import Path
from datetime import datetime
from statistics import mean
from collections import defaultdict

LAB = Path(".fluxcore/diag15")
OUT = Path("doc/experiments/2026-12-29/bug15")
TAGS = "A1 B1 C1 D1 D2 C2 B2 A2".split()


def load(d, name):
    path = d / (name + ".jsonl")
    return (
        [json.loads(line) for line in path.read_text().splitlines()]
        if path.exists()
        else []
    )


def export(name, rows):
    if rows:
        with (OUT / (name + ".csv")).open("w", newline="") as file:
            writer = csv.DictWriter(file, fieldnames=list(rows[0]), lineterminator="\n")
            writer.writeheader()
            writer.writerows(rows)


def epoch(s):
    return datetime.fromisoformat(s).timestamp()


def stats(tag, key, values):
    v = sorted(values)
    return dict(
        tag=tag,
        metric=key,
        n=len(v),
        **{
            label: round(v[math.ceil(len(v) * p) - 1], 3) if v else ""
            for label, p in [("p95_ms", 0.95), ("p99_ms", 0.99), ("max_ms", 1)]
        },
    )


def peak(jobs):
    edges = [
        (point, delta)
        for _, a, b, _ in jobs
        if b is not None
        for point, delta in [(a, 1), (b, -1)]
    ]
    high = active = 0
    for _, delta in sorted(edges):
        active += delta
        high = max(high, active)
    return high


def products(d, t):
    starts = {}
    visits = defaultdict(int)
    timings = {}
    for line in (d / "product.log").read_text().splitlines():
        timing = re.search(
            r"diag product thread=.*exec-(\d+) headerUs=(\d+) variantsUs=(\d+)", line
        )
        if timing:
            timings[timing[1]] = (int(timing[2]) / 1000, int(timing[3]) / 1000)
            continue
        match = re.search(r"exec-(\d+)\].*traceId=([0-9a-f-]+)", line)
        if not match:
            continue
        worker, key = match.groups()
        ts = epoch(line.split()[0])
        if "method=GET " in line:
            starts[key] = ts
            timings.pop(worker, None)
        elif "result=200 code=OK" in line and key in starts:
            start = starts.pop(key)
            visits[key] += 1
            if start >= t:
                first, second = timings.pop(worker, ("", ""))
                yield dict(
                    tag=d.name,
                    start_s=round(start - t, 3),
                    visit=visits[key],
                    elapsed_ms=round(1000 * (ts - start)),
                    header_ms=first,
                    variants_ms=second,
                )


def cpu(d, t):
    events = json.loads(
        subprocess.check_output(
            [
                "jfr",
                "print",
                "--json",
                "--events",
                "jdk.CPULoad,jdk.GCPhasePause",
                str(d / "product.jfr"),
            ]
        )
    )["recording"]["events"]
    for event in events:
        v = event["values"]
        sec = epoch(v["startTime"]) - t
        if -10 <= sec < 60:
            yield dict(
                tag=d.name,
                second=round(sec, 4),
                host_pct=round(v["machineTotal"] * 100, 2)
                if "machineTotal" in v
                else "",
                product_pct=round((v["jvmUser"] + v["jvmSystem"]) * 100, 2)
                if "jvmUser" in v
                else "",
                gc_pause=v.get("duration", ""),
            )


def main():
    OUT.mkdir(exist_ok=True, parents=True)
    audits = []
    windows = []
    rounds = []
    metrics = []
    sampling = []
    queries = []
    usage = []
    pools = []
    resources = []
    sql = []
    for tag in TAGS:
        d = LAB / tag
        if not (d / "cleanup.out").exists():
            break
        assert (d / "cleanup.out").read_text().count(" stopped") == 4
        log = (d / "bench.out").read_text()
        match = re.search("release ([0-9]+) skew (\\S+)", log)
        if not match:
            print(tag, "no measurement window")
            break
        t = int(match[1])
        jobs = load(d, "sampler")
        for j, a, b, status in sorted(jobs):
            sampling.append(
                dict(
                    tag=tag,
                    planned_s=j,
                    start_s=round(a, 4),
                    end_s=round(b, 4) if b else "",
                    status=status,
                )
            )
        calls = list(products(d, t))
        queries.extend(calls)
        points = list(cpu(d, t))
        usage.extend(points)
        samples = [
            p["host_pct"]
            for p in points
            if 0 <= p["second"] < 60 and p["host_pct"] != ""
        ]
        for ts, p in load(d, "pool"):
            acq = p.get("29083acquire", ["", "", ""])
            pools.append(
                dict(
                    tag=tag,
                    second=round(ts - t, 3),
                    acquires=acq[0],
                    total_s=acq[1],
                    max_s=acq[2],
                    pending=p.get("29083pending", [""])[0],
                    timeouts=p.get("29083timeout", [""])[0],
                )
            )
        for r in load(d, "resources"):
            if len(r) == 7 and r[0] >= t - 10:
                for line in r[5].splitlines():
                    label, pct, mem = line.split(maxsplit=2)
                    assert label.startswith("fluxcore-bug15-")
                    resources.append(
                        dict(
                            tag=tag,
                            second=round(r[0] - t, 3),
                            container=label.split("-")[-1],
                            cpu=pct,
                            memory=mem,
                            host_rss_kib=r[2],
                            java_rss_kib=r[4],
                            cost_s=round(r[-1], 3),
                        )
                    )
        for ts, data in load(d, "sql"):
            for line in data.splitlines():
                kind, count, total, longest, lock = line.split()
                assert kind in ("sku", "header")
                sql.append(
                    dict(
                        tag=tag,
                        second=round(ts - t, 3),
                        kind=kind,
                        count=count,
                        total_ms=int(total) / 1e9,
                        max_ms=int(longest) / 1e9,
                        lock_ms=int(lock) / 1e9,
                    )
                )
        ok = (d / "result.json").exists()
        if ok:
            n = 1000 if tag[0] in "CD" else 0
            stable = load(d, "stable")
            assert len(stable) == 9 and all(count == n for _, count, _ in stable)
            assert log.count("\t".join([str(10124 + n)] * 4) + "\n0\n0\n0") == 2
            events = load(d, "ledger")
            assert all(
                list(map(int, v.split())) == [62, 62, 60, 62, 62, 62, 60, 0, 0]
                for ts, v in events
            )
            q = load(d, "queues")[-2:]
            assert len({group for ts, group, parts, extra in q}) == 2
            assert all(
                ts >= t and len(parts) == 2 and all(r[3:] == ["0", "0"] for r in parts)
                for ts, group, parts, extra in q
            )
            audits.append(
                dict(
                    tag=tag,
                    stable_count=n,
                    stable_samples=len(stable),
                    grants_matched=10124 + n,
                    checks=2,
                    orders_including_warmup=62,
                    pending_before_cancel=60,
                    reserved_after_cancel=0,
                    conflicts=0,
                    last_mq_read_s=round(q[-1][0] - t, 3),
                    dlq_rows=sum(
                        x.startswith("%DLQ%")
                        for ts, g, parts, extra in q
                        for x in extra
                    ),
                )
            )
            for sec, ts, count, age in load(d, "drain"):
                windows.append(
                    dict(
                        tag=tag,
                        scheduled_s=sec,
                        observed_s=round(ts, 3),
                        queued=count,
                        oldest_s=age,
                    )
                )
            assert len(jobs) == 12 and all(r[3] in ("ok", "skipped") for r in jobs)
            assert len(load(d, "ledger")) == 2 and len(load(d, "intent")) == 62
            assert len(load(d, "http")) == 372
            assert tag[0] not in "BD" or peak(jobs) == 1
        result = json.loads((d / "result.json").read_text()) if ok else {}
        rounds.append(
            dict(
                tag=tag,
                complete=ok,
                skew_s=match[2],
                peak=peak(jobs),
                skips=sum(j[3] == "skipped" for j in jobs),
                cpu_n=len(samples),
                host_mean_pct=round(mean(samples), 2) if samples else "",
                http_ok=len(load(d, "http")) - 12,
                http_errors=len(load(d, "errors")),
                drain_s=result["drain"][2] if ok and tag[0] in "CD" else "",
            )
        )
        for visit in (1, 2):
            metrics.append(
                stats(
                    tag,
                    "product" + str(visit),
                    [row["elapsed_ms"] for row in calls if row["visit"] == visit],
                )
            )
        if ok:
            for key, pairs in load(d, "latency")[0].items():
                metrics.append(stats(tag, key, [ms for _, ms in pairs]))
        else:
            for kind in ("preview", "order", "claim"):
                metrics.append(
                    stats(
                        tag,
                        kind + "_observed_response",
                        [ms for k, _, ms, *_ in load(d, "http")[12:] if k == kind],
                    )
                )
            break
    for name, rows in dict(
        rounds=rounds,
        metrics=metrics,
        sampling=sampling,
        queries=queries,
        usage=usage,
        pools=pools,
        resources=resources,
        sql=sql,
        audits=audits,
        windows=windows,
    ).items():
        export(name, rows)
    print(rounds[-1:] or "no complete observations")


if __name__ == "__main__":
    main()
