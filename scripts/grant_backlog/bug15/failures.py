"""Correlate D2 client errors with Product and Inventory without exporting IDs."""

from evidence import LAB, OUT, load, export, epoch
from collections import Counter
import re, subprocess, json


def main():
    d = LAB / "D2"
    t = int(re.search("release ([0-9]+) skew", (d / "bench.out").read_text())[1])
    order = (d / "order.log").read_text()
    inventory = (d / "inventory.log").read_text()
    product = (d / "product.log").read_text().splitlines()
    port = int(
        re.search(r"127\.0\.0\.1:(\d+)", (d / "product.properties").read_text())[1]
    )
    events = json.loads(
        subprocess.check_output(
            [
                "jfr",
                "print",
                "--json",
                "--events",
                "jdk.SocketRead",
                str(d / "product.jfr"),
            ]
        )
    )["recording"]["events"]
    reads = []
    for event in events:
        v = event["values"]
        sec = epoch(v["startTime"]) - t
        if v["port"] == port and 0 <= sec < 60:
            duration = float(re.fullmatch("PT([0-9.]+)S", v["duration"])[1]) * 1000
            reads.append((sec, v["eventThread"]["javaName"], duration))
    rows = []
    for received, method, status, key in load(d, "errors"):
        assert method == "POST" and status == 503
        assert f"diag inventory trace={key} type=TimeoutException" in inventory
        stages = dict(
            re.findall(
                r"trace=" + re.escape(key) + r" stage=(\w+) elapsedUs=(\d+)", order
            )
        )
        kind = "preview" if "body" in stages else "order"
        hits = [line for line in product if key in line]
        assert len(hits) == 4 and all("result=200" in line for line in hits[1::2])
        a, b, c, e = [epoch(line.split()[0]) - t for line in hits]
        worker = re.search(r"exec-(\d+)\]", hits[2])[1]
        observed = [
            ms
            for start, thread, ms in reads
            if c - 0.001 <= start < e + 0.001 and thread.endswith("exec-" + worker)
        ]
        rows.append(
            dict(
                kind=kind,
                received_s=round(received - t, 3),
                status=status,
                inventory_error="TimeoutException",
                inventory_ms=int(stages["inventory"]) / 1000,
                first_ms=round((b - a) * 1000),
                second_start_s=round(c, 3),
                second_ms=round((e - c) * 1000),
                mysql_socket_reads=len(observed),
                mysql_max_read_ms=round(max(observed), 3) if observed else "",
            )
        )
    assert Counter(r["kind"] for r in rows) == {"preview": 6, "order": 1}
    assert (
        len(load(d, "intent")) == 38
        and sum(no is None for key, no in load(d, "lookups")) == 1
    )
    assert all(r["second_ms"] > 500 for r in rows)
    OUT.mkdir(exist_ok=True, parents=True)
    export("failures", rows)


if __name__ == "__main__":
    main()
