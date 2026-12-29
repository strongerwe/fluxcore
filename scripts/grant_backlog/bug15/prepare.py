"""Generate independent trial scripts from the Day 12 load driver, without editing it."""

from pathlib import Path
import os, sys, re

if not __debug__:
    raise SystemExit("assertions required")
os.umask(0o077)
src = Path(__file__).resolve().parent
lab = Path(".fluxcore/diag15").resolve()
assert lab.parent.parent == Path.cwd() and lab.name == "diag15"
tag = sys.argv[1]
assert re.fullmatch(r"(T[0-9]+|[ABCD][12])", tag)
out = lab / ("driver-" + tag)
out.mkdir()
prefix = "bug15-" + tag.lower() + "-v1"
for name in "base db seed mq redis_init start measure smoke cleanup run bench".split():
    s = (
        (src.parent / (name + ".py"))
        .read_text()
        .replace("p1d12", prefix)
        .replace("backlog12", "diag15")
    )
    if name == "run":
        s = s.replace("[ABC][0-9]+", tag)
    if name == "db":
        s = s.replace('db="fluxcore_product"', 'db="day3_product_test"')
        s = s.replace('and m.name[0] == "A"', "").replace(
            'str(int(m.name[0] != "A"))', '"0"'
        )
        s = (
            s.replace('"--rm",', "")
            .replace('"--tmpfs",', "")
            .replace('"/var/lib/mysql:rw,size=1g",', "")
        )
    if name == "start":
        s = (
            s.replace('sys.argv[1][0] == "C"', "False")
            .replace("if i == 1\n", "if i in (1,3)\n")
            .replace('str(m / "auth.jfr")', 'str(m / (n+".jfr"))')
        )
    if name == "measure":
        s = (
            s[: s.index('    if m.name.startswith("C"):')]
            + "    assert not snaps\n    return snaps\n"
        )
        s = s.replace("(29085, 29087, 29084)", "(29085, 29087, 29084, 29083)")
    if name == "bench":
        s = s.replace(
            '100 if m.name.startswith("C0") else 1000',
            '1000 if m.name[0] in "CD" else 0',
        )
        s = s.replace(
            "zero = clock()\nwith cf.ThreadPoolExecutor(12)",
            (src / "hooks.py").read_text()
            + "\nzero = clock()\nwith cf.ThreadPoolExecutor(12)",
        )
        s = s.replace(
            'data, tr = api(i, "orders",',
            'intend(i,q)\n                data, tr = api(i, "orders",',
        )
        s = s.replace(
            "abs(age - (300 - wait)) <= 1", "(not n or abs(age - (300 - wait)) <= 1)"
        )
        s = s.replace("jobs.append(pool.submit(mq))", "schedule(pool,jobs,j)")
        s = (
            s[: s.index("for _ in range(35):")]
            + s[s.index("snaps = snapshots(t, n)") :]
        )
        s = s.replace("        sample()", "        sample()\n        sql_times()")

        s = s.replace("min(old)", "min(old,default=0)").replace(
            "max(old)", "max(old,default=0)"
        )
        first = s.index("        for _ in range(30):\n            states")
        last = s.index("        mq()\n    except Exception as diagnostic:", first)
        s = s[:first] + "        recover()\n" + s[last:]
        s = s.replace(
            'print("load complete"', 'monitor_stop.set()\nprint("load complete"'
        )
        s = s.replace('print("release",', 'start_monitor()\nprint("release",')
        s = s.replace(
            "with cf.ThreadPoolExecutor(4) as pool:",
            "verify_orders(60)\nwith cf.ThreadPoolExecutor(4) as pool:",
        )
        s = s.replace(
            "    if not r.ok:",
            '    if not r.ok:\n        write("errors.jsonl",[time.time(),method,r.status_code,r.headers.get("X-Trace-Id")])',
        )
        assert "        recover()" in s and "min(old,default=0)" in s
        assert (
            "schedule(pool" in s
            and "verify_orders(60)" in s
            and "intend(i,q)" in s
            and "start_monitor()" in s
        )
    if name == "db":
        assert "--rm" not in s and "--tmpfs" not in s
    compile(s, name, "exec")
    (out / (name + ".py")).write_text(s)
