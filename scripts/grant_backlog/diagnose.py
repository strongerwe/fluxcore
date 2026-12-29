"""Read archived evidence only. Emit no customer, credential, or trace identifiers."""

from datetime import datetime
from collections import defaultdict
import json
import re
import subprocess
from report import LAB, OUT, export, lines


def epoch(value):
    return datetime.fromisoformat(value).timestamp()


def inspect(d):
    t = int(re.search(r"release (\d+) skew", (d / "bench.out").read_text())[1])
    events = json.loads(
        subprocess.check_output(
            ["jfr", "print", "--json", "--events", "jdk.CPULoad", str(d / "auth.jfr")]
        )
    )["recording"]["events"]
    buckets = [defaultdict(list) for _ in range(25)]
    for event in events:
        v = event["values"]
        s = epoch(v["startTime"]) - t
        if -5 <= s < 20:
            buckets[int(s + 5)]["cpu"].append(round(100 * v["machineTotal"], 2))
    for ts, group, *_ in lines(d, "queues"):
        if t <= ts < t + 20:
            buckets[int(ts - t) + 5][group].append(round(ts - t, 4))
    starts = {}
    visits = defaultdict(int)
    for line in (d / "product.log").read_text().splitlines():
        match = re.search(r"traceId=([a-f0-9-]+)", line)
        if not match:
            continue
        key = match[1]
        ts = epoch(line.split()[0])
        if "method=GET " in line:
            assert key not in starts
            starts[key] = ts
        elif "result=200 code=OK" in line and key in starts:
            start = starts.pop(key)
            visits[key] += 1
            if t <= start < t + 20:
                assert visits[key] <= 2
                buckets[int(start - t) + 5][visits[key]].append(
                    round((ts - start) * 1000)
                )
    for i, b in enumerate(buckets):
        yield dict(
            attempt=d.name,
            second=i - 5,
            cpu_samples_pct="|".join(map(str, b["cpu"])),
            first_n=len(b[1]),
            first_max_ms=max(b[1], default=""),
            second_n=len(b[2]),
            second_max_ms=max(b[2], default=""),
            grant_returns_s="|".join(map(str, b["fc_marketing_grant_v1_c"])),
            order_returns_s="|".join(map(str, b["fc_marketing_order_v1"])),
        )


if __name__ == "__main__":
    OUT.mkdir(parents=True, exist_ok=True)
    export(
        "diagnostic",
        [row for tag in ("C0", "A1-inflight", "A1") for row in inspect(LAB / tag)],
    )
