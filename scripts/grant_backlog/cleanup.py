from pathlib import Path
import re, subprocess

d = Path(__file__).parent
for p, name in [
    ("broker", "p1d12-broker"),
    ("namesrv", "p1d12-namesrv"),
    ("redis", "p1d12-redis"),
    ("container", "p1d12-check"),
]:
    if not (d / p).exists():
        continue
    c = (d / p).read_text().strip()
    assert re.fullmatch("[a-f0-9]{64}", c)
    assert (
        subprocess.check_output(
            ["docker", "inspect", "-f", "{{.Name}}", c], text=True
        ).strip()
        == "/fluxcore-" + name
    )
    subprocess.run(
        ["docker", "stop", "-t", "5", c], check=True, stdout=subprocess.DEVNULL
    )
    print(name, "stopped")
