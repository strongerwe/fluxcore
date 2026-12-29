import os, sys, pathlib, subprocess as sp, shutil, time, socket, re

if not __debug__:
    raise SystemExit("assertions required")
os.umask(0o077)
src = pathlib.Path(__file__).resolve().parent
lab = pathlib.Path(".fluxcore/backlog12").resolve()
assert lab.parent.parent == pathlib.Path.cwd()
env = {
    k: os.environ[k]
    for k in ("HOME", "PATH", "LANG", "JAVA_HOME", "TMPDIR", "DOCKER_HOST")
    if k in os.environ
}
env.update(PYTHONUNBUFFERED="1", PYTHONDONTWRITEBYTECODE="1")
assert not os.environ.get("DOCKER_HOST"), "use local Docker context"
assert (
    sp.check_output(
        ["docker", "context", "inspect", "--format", "{{.Endpoints.docker.Host}}"],
        text=True,
    )
    .strip()
    .startswith("unix://")
)
for tag in sys.argv[1:]:
    assert re.fullmatch("[ABC][0-9]+", tag)
    for port in [7173, 7174, 21909, 21911, 29876, *range(29080, 29089)]:
        ipv6 = port == 29081
        with socket.create_server(
            ("::1" if ipv6 else "127.0.0.1", port),
            family=socket.AF_INET6 if ipv6 else socket.AF_INET,
        ):
            pass
    d = lab / tag
    d.mkdir()
    for p in src.glob("*.py"):
        shutil.copy(p, d)

    def run(n):
        print(time.strftime("%T"), tag, n, flush=True)
        with (d / (n + ".out")).open("w") as out:
            sp.run(
                [sys.executable, str(d / (n + ".py"))],
                env=env,
                stdout=out,
                stderr=sp.STDOUT,
                check=True,
            )

    proc = None
    try:
        for n in ["db", "redis_init", "mq"]:
            run(n)
        proc = sp.Popen(
            [sys.executable, str(d / "start.py"), tag],
            env=env,
            stdout=(d / "start.out").open("w"),
            stderr=sp.STDOUT,
        )
        for _ in range(90):
            assert proc.poll() is None
            if (
                (d / "marketing.log").exists()
                and all(
                    "Started " in (d / (n + ".log")).read_text(errors="ignore")
                    for n in "gateway auth user product inventory order payment marketing cart".split()
                    if (d / (n + ".log")).exists()
                )
                and (d / "cart.log").exists()
            ):
                break
            time.sleep(1)
        else:
            raise RuntimeError("startup")
        run("base")
        run("seed")
        run("bench")
    finally:
        if proc:
            (d / "stop").touch()
            proc.wait(timeout=90)
        run("cleanup")
