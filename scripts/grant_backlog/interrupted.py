"""Export only observed data. Missing terminal facts must stay missing."""

from report import LAB, OUT, lines, export
import json


def main():
    OUT.mkdir(exist_ok=True, parents=True)
    pre = json.loads((LAB / "C0/result.json").read_text())
    assert pre["group"] == "C0"
    (OUT / "preflight.json").write_text(json.dumps(pre, indent=2) + "\n")
    samples = []
    requests = []
    for tag in ("A1-inflight", "A1"):
        d = LAB / tag
        assert not (d / "result.json").exists()
        assert (d / "cleanup.out").read_text().count(" stopped") == 4
        for wait, count, age in lines(d, "stable"):
            samples.append(
                dict(
                    attempt=tag,
                    scheduled_s=-wait,
                    observed_s="",
                    queued=count,
                    oldest_s=age,
                )
            )
        for sec, ts, count, age in lines(d, "drain"):
            samples.append(
                dict(
                    attempt=tag,
                    scheduled_s=sec,
                    observed_s=round(ts, 6),
                    queued=count,
                    oldest_s=age,
                )
            )
        for kind, start, ms, *_ in lines(d, "http")[12:]:
            requests.append(
                dict(attempt=tag, metric=kind, start_s=round(start, 6), response_ms=ms)
            )
    export("interrupted-queues", samples)
    export("interrupted-responses", requests)


if __name__ == "__main__":
    main()
