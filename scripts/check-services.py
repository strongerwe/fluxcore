"""Smoke-test the packaged FluxCore services on temporary loopback ports."""

import json
import os
import socket
import subprocess
import tempfile
import time
from contextlib import contextmanager
from pathlib import Path
from urllib.request import urlopen

ROOT = Path(__file__).resolve().parents[1]
JAVA = str(Path(os.environ["JAVA_HOME"]) / "bin/java") if os.getenv("JAVA_HOME") else "java"
SERVICES = ("gateway", "auth", "user", "product", "inventory", "cart", "order", "payment", "marketing", "search")


def command(service, port):
    jars = list((ROOT / f"fluxcore-{service}" / "target").glob(f"fluxcore-{service}-*.jar"))
    if len(jars) != 1:
        raise RuntimeError(f"{service}: expected one application JAR, run mvn clean verify first")
    return [JAVA, "-jar", str(jars[0]), "--server.address=127.0.0.1", f"--server.port={port}"]


def check_health(port):
    with urlopen(f"http://127.0.0.1:{port}/actuator/health", timeout=2) as response:
        if response.status != 200 or json.load(response) != {"status": "UP"}:
            raise RuntimeError(f"Unexpected health response on port {port}")


@contextmanager
def running(service):
    with socket.socket() as sock:
        sock.bind(("127.0.0.1", 0))
        port = sock.getsockname()[1]
    with tempfile.TemporaryFile() as log:
        process = subprocess.Popen(command(service, port), stdout=log, stderr=subprocess.STDOUT)
        try:
            deadline = time.monotonic() + 45
            while process.poll() is None and time.monotonic() < deadline:
                try:
                    check_health(port)
                    break
                except OSError:
                    time.sleep(0.25)
            else:
                log.seek(0)
                raise RuntimeError(f"{service} failed to start: {log.read()[-2000:].decode(errors='replace')}")
            print(f"{service} on {port}: 200 UP", flush=True)
            yield port
        finally:
            if process.poll() is None:
                process.terminate()
                try:
                    process.wait(timeout=15)
                except subprocess.TimeoutExpired:
                    process.kill()
                    process.wait()


def main():
    with running("gateway") as port:
        for service in SERVICES[1:]:
            with running(service):
                pass
            check_health(port)

        # 只占用本次脚本启动的网关端口，避免影响已有进程。
        result = subprocess.run(command("auth", port), stdout=subprocess.PIPE,
                                stderr=subprocess.STDOUT, text=True, timeout=45)
        if result.returncode == 0 or f"Port {port} was already in use" not in result.stdout:
            raise RuntimeError("Expected a diagnostic for the occupied gateway port")
        check_health(port)
        print("Port conflict rejected, gateway still UP")


if __name__ == "__main__":
    main()
