from db import *
import socket

os.umask(0o077)
m = m.resolve()
root = m.parents[1]
assert (
    cmd("docker", "inspect", "-f", "{{.Name}}", (m / "container").read_text())
    == "/fluxcore-p1d12-check"
)
(m / "mall").mkdir()
for src, dest, key in [
    ("auth-to-user", "user", "fluxcore.auth.service-hash"),
    ("user-to-auth", "auth", "fluxcore.introspection-hash"),
    ("mall/auth", "mall/auth", "fluxcore.mall.hash"),
    ("mall/user", "mall/user", "fluxcore.mall.hash"),
]:
    secret = secrets.token_hex(24)
    hashed = cmd("htpasswd", "-niBC", "12", "lab", input=secret + "\n").split(":")[1]
    assert hashed.startswith("$2")
    (m / (src + ".password")).write_text(secret)
    with (m / (dest + ".properties")).open("a") as out:
        out.write(key + "=" + hashed + "\n")
common = "staff-local,mall-local,product-local,inventory-local,address-local,order-local,payment-local,marketing-local,cart-local"
profs = {
    0: common,
    1: "staff-local,mall-local",
    2: common,
    3: "product-local",
    4: "inventory-local,order-local,payment-local",
    5: "order-local,payment-local,marketing-local",
    6: "order-local,payment-local",
    7: "marketing-local",
    8: "cart-local",
}
ps = []
try:
    for i in profs:
        n = "gateway auth user product inventory order payment marketing cart".split()[
            i
        ]
        port = 29080 + i
        with socket.create_server(
            ("::1" if i == 1 else "127.0.0.1", port),
            family=socket.AF_INET6 if i == 1 else socket.AF_INET,
        ):
            pass
        f = m / (n + ".properties")
        if i not in (0, 1):
            assert ("/" + ("day3_" + n + "_test")) in f.read_text()
        env = {
            **os.environ,
            "SPRING_PROFILES_ACTIVE": profs[i],
            "SERVER_PORT": str(port),
            "FLUXCORE_" + n.upper() + "_SETTINGS": str(f),
            "MANAGEMENT_ENDPOINTS_WEB_EXPOSURE_INCLUDE": "health,metrics",
            "FLUXCORE_MARKETING_FLASH_REVIEW_ENABLED": "true",
        }
        if i not in (0, 1):
            env["SPRING_DATASOURCE_URL"] = (
                f.read_text().splitlines()[0].split("=", 1)[1]
            )
        if i != 1:
            env["SERVER_ADDRESS"] = "127.0.0.1"
        jar = next((m.parent / ("fluxcore-" + n) / "target").glob("*SNAPSHOT.jar"))
        if i == 7:
            env["FLUXCORE_MARKETING_GRANT_RECONCILIATION_ENABLED"] = "true"
            env["FLUXCORE_MARKETING_GRANT_RECONCILIATION_QUEUE_FIRST_ENABLED"] = str(
                sys.argv[1][0] == "C"
            ).lower()
        env["FLUXCORE_AUTH_MACHINE_SECRET_EARLY_REVIEW_ENABLED"] = "true"
        env["FLUXCORE_ORDER_PREVIEW_COMBINED_ADDRESS_ENABLED"] = "true"
        ps.append(
            sp.Popen(
                [
                    "java",
                    *(
                        ["-Dcom.rocketmq.remoting.client.closeSocketIfTimeout=false"]
                        if i == 7
                        else []
                    ),
                    *(
                        [
                            "-XX:StartFlightRecording=filename="
                            + str(m / "auth.jfr")
                            + ",settings=default,dumponexit=true,maxsize=32m"
                        ]
                        if i == 1
                        else []
                    ),
                    "-Xmx256m",
                    "-XX:ActiveProcessorCount=4",
                    "-jar",
                    str(jar),
                    "--fluxcore.marketing.flash-review.enabled=true",
                ],
                env=env,
                stdout=(m / (n + ".log")).open("w"),
                stderr=sp.STDOUT,
            )
        )
        time.sleep(0.4)
    while not (m / "stop").exists() and all(p.poll() == None for p in ps):
        time.sleep(0.25)
finally:
    for p in ps:
        if p.poll() == None:
            p.terminate()
    for p in ps:
        p.wait()
