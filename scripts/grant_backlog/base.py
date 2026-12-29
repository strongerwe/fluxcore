from db import *
import uuid, json, threading, concurrent.futures as cf

os.umask(0o077)
assert (
    cmd("docker", "inspect", "-f", "{{.Name}}", (m / "container").read_text())
    == "/fluxcore-p1d12-check"
)
assert (
    cmd("docker", "inspect", "-f", "{{.Name}}", (m / "broker").read_text())
    == "/fluxcore-p1d12-broker"
)
udb = "day3_user_test"
mk = "day3_marketing_test"
import requests, base64, hashlib, re
from urllib.parse import urlsplit, parse_qs

mall = "http://127.0.0.1:7173"
issuer = "http://[::1]:29081/mall"


def fields(page):
    return dict(re.findall('name="(_csrf|challenge)" value="([^"]+)"', page.text))


def oauth(login, reg=False):
    password = pw

    def session():
        return client()

    if reg:
        x = session()
        page = x.get(issuer + "/register")
        r = x.post(
            issuer + "/register",
            data=dict(fields(page), login=login, password=password, displayName="test"),
            allow_redirects=False,
        )
        assert r.status_code == 302
    s = session()
    v = secrets.token_urlsafe(64)
    challenge = (
        base64.urlsafe_b64encode(hashlib.sha256(v.encode()).digest())
        .rstrip(b"=")
        .decode()
    )
    q = dict(
        response_type="code",
        client_id="fluxcore-mall-web",
        redirect_uri=mall + "/auth/callback",
        nonce=secrets.token_urlsafe(24),
        scope="openid mall.access",
        state=secrets.token_urlsafe(24),
        code_challenge_method="S256",
        code_challenge=challenge,
    )
    r = s.get(issuer + "/oauth2/authorize", params=q, allow_redirects=False)
    assert r.status_code == 302, (r.status_code, r.text[:20])
    if r.headers["Location"] == issuer + "/login":
        page = s.get(issuer + "/login")
        r = s.post(
            issuer + "/login",
            data=dict(fields(page), username=login, password=password),
            allow_redirects=False,
        )
        assert r.status_code == 302 and "/oauth2/authorize" in r.headers["Location"], (
            "login",
            r.status_code,
            urlsplit(r.headers.get("Location", "")).path,
        )
        assert r.headers["Location"].startswith(issuer + "/")
        r = s.get(r.headers["Location"], allow_redirects=False)
    assert r.status_code == 302 and r.headers["Location"].startswith(
        mall + "/auth/callback?"
    ), ("callback", r.status_code)
    code = parse_qs(urlsplit(r.headers["Location"]).query)["code"][0]
    tx = dict(
        client_id=q["client_id"],
        redirect_uri=q["redirect_uri"],
        grant_type="authorization_code",
        code=code,
        code_verifier=v,
    )
    r = session().post(issuer + "/oauth2/token", headers={"Origin": mall}, data=tx)
    assert r.status_code == 200
    return r.json()["access_token"]


p = m / "test.key"
if not p.exists():
    p.write_text(secrets.token_urlsafe(15))
pw = p.read_text()


class Local(requests.Session):
    def send(self, request, **kw):
        assert urlsplit(request.url).netloc in [
            "127.0.0.1:2908" + str(i) for i in range(9)
        ] + ["[::1]:29081"]
        kw["timeout"] = kw.get("timeout") or 8
        return super().send(request, **kw)


def client():
    s = Local()
    s.trust_env = False
    return s


gw = "http://127.0.0.1:29080/api/mall/"
if __name__ == "__main__":
    print(
        sql(
            "SELECT db,COUNT(*) FROM information_schema.processlist WHERE db IS NOT NULL GROUP BY db",
            udb,
        )
    )
    for port in (29087, 29085, 29082):
        r = client().get(
            f"http://127.0.0.1:{port}/actuator/metrics/hikaricp.connections.acquire"
        )
        print(port, r.status_code, r.text[:120])
    t = oauth("p2member0", sql("SELECT COUNT(*) FROM customer_account", udb) == "0")
    print(
        "OAuth",
        client().get(gw + "me", headers={"Authorization": "Bearer " + t}).status_code,
    )
