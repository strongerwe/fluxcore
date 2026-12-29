from db import *

os.umask(0o077)
s = secrets.token_hex(28)
rid = cmd(
    "docker",
    "run",
    "--rm",
    "-d",
    "--pull=never",
    "--name",
    "fluxcore-p1d12-redis",
    "-p",
    "127.0.0.1::6379",
    "-e",
    "REDISCLI_AUTH",
    "redis:7.4-alpine",
    "sh",
    "-ec",
    'exec redis-server --requirepass "$REDISCLI_AUTH"',
    env={**os.environ, "REDISCLI_AUTH": s},
)
(m / "redis").write_text(rid)
with (m / "marketing.properties").open("a") as f:
    f.write(
        "spring.data.redis.port="
        + cmd("docker", "port", rid, "6379/tcp").split(":")[-1]
        + "\nspring.data.redis.password="
        + s
        + "\n"
    )
