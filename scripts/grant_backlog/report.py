"""Export anonymous evidence from completed trials only. Never pool percentiles."""

from collections import Counter
import csv
import json
import math
import re
from pathlib import Path
from statistics import median

LAB = Path(".fluxcore/backlog12")
TAGS = "A1 B1 C1 B2 C2 A2 C3 A3 B3".split()
OUT = Path("doc/experiments/2026-12-29/backlog")


def lines(d, key):
    return [
        json.loads(line) for line in (d / (key + ".jsonl")).read_text().splitlines()
    ]


def export(name, rows):
    with (OUT / (name + ".csv")).open("w", newline="") as f:
        writer = csv.DictWriter(f, fieldnames=list(rows[0]), lineterminator="\n")
        writer.writeheader()
        writer.writerows(rows)


def percentile(values, p):
    return sorted(values)[math.ceil(len(values) * p) - 1]


def summary(d):
    info = json.loads((d / "result.json").read_text())
    assert info["group"] == d.name
    assert (d / "cleanup.out").read_text().count(" stopped") == 4
    log = (d / "bench.out").read_text()
    assert log.count("11124\t11124\t11124\t11124") == 2
    assert len(lines(d, "stable")) == 9
    assert all(count == 1000 for _, count, _ in lines(d, "stable"))
    lines_issued = lines(d, "issued")[0]
    assert len(lines_issued) == 1000
    assert len(lines(d, "http")) == 372
    drain = lines(d, "drain")
    assert drain[-1][2] == 0
    result = dict(
        group=d.name,
        t50_s=info["drain"][0],
        t95_s=info["drain"][1],
        drain_s=info["drain"][2],
        oldest_s=max(r[-1] for r in drain),
        stable_snapshots=len(info["snap"]),
        max_snapshot_ms=max(info["snap"], default=""),
    )
    result["release_epoch"], result["skew_s"] = re.search(
        r"release (\d+) skew (\S+)", log
    ).groups()
    result["caught_up_checked_s"] = round(
        float(re.search(r"caught up (\S+)", log)[1]), 3
    )
    result["second_audit_s"] = round(
        float(re.findall(r"^audit (\S+)", log, re.M)[1]), 3
    )
    result["plan_index"] = (
        log.split("stable passed")[1].strip().splitlines()[0].split("\t")[6]
    )
    log_m = (d / "marketing.log").read_text()
    cycles = re.findall(r"grant audit cycle elapsedMs=(\d+)", log_m)
    result["max_cycle_ms"] = max(map(int, cycles), default="")
    assert bool(cycles) == d.name.startswith("C")
    latency = lines(d, "latency")[0]
    for metric, expected in [("preview", 180), ("order", 60), ("claim", 120)]:
        pairs = latency[metric]
        assert len(pairs) == expected
        for suffix in ("", "Overlap"):
            values = [
                ms
                for start, ms in pairs
                if not suffix or 0 <= start < max(lines_issued)
            ]
            name = metric + suffix
            count, *stats = info[name]
            assert count == len(values)
            result[name + "_n"] = count
            for label, p, val in zip(("p95", "p99", "max"), (0.95, 0.99, 1), stats):
                assert val == (round(percentile(values, p), 3) if values else None)
                result[name + "_" + label + "_ms"] = val
    points = [x[1] for x in lines(d, "pool")]
    for port in ("29085", "29087", "29084"):
        a, b = [row[port + "acquire"] for row in (points[0], points[-1])]
        result[port + "_mean_wait_ms"] = (
            round((b[1] - a[1]) * 1000 / (b[0] - a[0]), 4) if b[0] > a[0] else ""
        )
        result[port + "_timeouts"] = (
            points[-1][port + "timeout"][0] - points[0][port + "timeout"][0]
        )
    for k in ("time", "waits"):
        a, b = [
            int(
                dict(x.split("\t") for x in p["locks"].splitlines())[
                    "Innodb_row_lock_" + k
                ]
            )
            for p in (points[0], points[-1])
        ]
        result["lock_" + k] = b - a
    return result


def compare(rows):
    out = []
    for key in (
        "drain_s",
        "preview",
        "order",
        "claim",
        "previewOverlap",
        "orderOverlap",
        "claimOverlap",
    ):
        is_time = key == "drain_s"
        field = key if is_time else key + "_p95_ms"
        enough = is_time or all(r[key + "_n"] >= 20 for r in rows)
        row = {"metric": key}
        for g in "ABC":
            values = [r[field] for r in rows if r["group"][0] == g]
            assert len(values) == 3
            row[g] = median(values) if None not in values else None
        for x, y in ("BA", "CA", "CB"):
            row[x + "_vs_" + y + "_pct"] = (
                round(100 * (row[x] / row[y] - 1), 3) if row[x] and row[y] else ""
            )
        row["gate"] = (
            "INSUFFICIENT"
            if not enough
            else "PASS"
            if max(row["B"], row["C"]) <= row["A"] * 1.1
            else "HOLD"
        )
        out.append(row)
    return out


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    rows = [summary(LAB / tag) for tag in TAGS]
    export("rounds", rows)
    export("comparison", compare(rows))
    raw = []
    drain = []
    throughput = []
    queues = []
    samples = []
    stable = []
    for tag in TAGS:
        d = LAB / tag
        t = int(rows[TAGS.index(tag)]["release_epoch"])
        for before, count, age in lines(d, "stable"):
            stable.append(
                dict(group=tag, relative_s=-before, queued=count, oldest_s=age)
            )
        completed = Counter(math.floor(s) for s in lines(d, "issued")[0])
        for second in range(max(completed) + 1):
            throughput.append(dict(group=tag, second=second, issued=completed[second]))
        if tag.startswith("C"):
            for ts, fields in lines(d, "snapshots"):
                if ts >= t - 90:
                    samples.append(
                        dict(group=tag, observed_s=round(ts - t, 3), **fields)
                    )
        for ts, consumer, parts, extra in lines(d, "queues"):
            if ts < t:
                continue
            for partition, broker, offset, diff, inflight in parts:
                queues.append(
                    dict(
                        group=tag,
                        observed_s=round(ts - t, 3),
                        consumer=consumer,
                        partition=partition,
                        broker=broker,
                        offset=offset,
                        diff=diff,
                        inflight=inflight,
                        retry_rows=sum(x.startswith("%RETRY%") for x in extra),
                        dlq_rows=sum(x.startswith("%DLQ%") for x in extra),
                    )
                )
        for metric, pairs in lines(d, "latency")[0].items():
            for start, ms in sorted(pairs):
                raw.append(
                    dict(
                        group=tag, metric=metric, start_s=round(start, 6), elapsed_ms=ms
                    )
                )
        for sec, ts, count, age in lines(d, "drain"):
            drain.append(
                dict(
                    group=tag,
                    scheduled_s=sec,
                    observed_s=round(ts, 3),
                    queued=count,
                    oldest_s=age,
                )
            )
    export("stable", stable)
    export("snapshots", samples)
    export("throughput", throughput)
    export("queues", queues)
    export("requests", raw)
    export("drain", drain)


if __name__ == "__main__":
    main()
