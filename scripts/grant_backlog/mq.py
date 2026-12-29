from db import *

os.umask(0o077)
image = "apache/rocketmq:5.3.2"


def run(name, *args, env=None):
    f = m / name
    assert not f.exists()
    cid = cmd(
        "docker",
        "run",
        "--pull=never",
        "-d",
        "--rm",
        "--name",
        "fluxcore-p1d12-" + name,
        *args,
        env=env,
    )
    f.write_text(cid)
    return cid


ns = run(
    "namesrv",
    "-p",
    "127.0.0.1:29876:9876",
    "-p",
    "127.0.0.1:21911:21911",
    "-p",
    "127.0.0.1:21909:21909",
    image,
    "sh",
    "mqnamesrv",
)
acl = "globalWhiteRemoteAddresses: []\naccounts:\n"
for svc in ("order", "inventory", "payment", "marketing"):
    secret = secrets.token_hex(28)
    key = "checkout_" + svc
    group = "fc_" + ("inventory_order" if svc == "inventory" else "order_stock") + "_v1"
    pub = "fc_order_stock_cmd_v1"
    sub = "fc_inventory_order_result_v1"
    if svc == "inventory":
        pub, sub = sub, pub
    if svc == "payment":
        pub, sub, group = (
            "fc_payment_order_result_v1",
            "fc_order_payment_cmd_v1",
            "fc_payment_order_v1",
        )
    if svc == "marketing":
        pub, sub, group = (
            "fc_benefit_order_result_v1",
            "fc_order_benefit_cmd_v1",
            "fc_marketing_order_v1",
        )
    acl += f'''  - accessKey: {key}
    secretKey: "{secret}"
    admin: false
    defaultTopicPerm: DENY
    defaultGroupPerm: DENY
    topicPerms:
      - {pub}=PUB
      - {sub}=SUB
      - %RETRY%{group}=PUB|SUB
    groupPerms:
      - {group}=PUB|SUB
'''.replace("- %RETRY%" + group + "=PUB|SUB", '- "%RETRY%' + group + '=PUB|SUB"')
    with (m / (svc + ".properties")).open("a") as f:
        f.write(
            f"fluxcore.mq.port=29876\nfluxcore.mq.key={key}\nfluxcore.mq.secret={secret}\n"
        )
acl = acl.replace(
    "      - fc_order_stock_cmd_v1=PUB",
    '      - fc_order_stock_cmd_v1=PUB\n      - fc_order_payment_cmd_v1=PUB\n      - fc_payment_order_result_v1=SUB\n      - "%RETRY%fc_order_payment_v1=PUB|SUB"',
).replace(
    "      - fc_order_stock_v1=PUB|SUB",
    "      - fc_order_stock_v1=PUB|SUB\n      - fc_order_payment_v1=PUB|SUB",
)
acl = acl.replace(
    "      - fc_order_stock_cmd_v1=PUB",
    '      - fc_order_stock_cmd_v1=PUB\n      - fc_order_benefit_cmd_v1=PUB\n      - fc_benefit_order_result_v1=SUB\n      - "%RETRY%fc_order_benefit_v1=PUB|SUB"',
).replace(
    "      - fc_order_stock_v1=PUB|SUB",
    "      - fc_order_stock_v1=PUB|SUB\n      - fc_order_benefit_v1=PUB|SUB",
)
acl = acl.replace(
    "      - fc_benefit_order_result_v1=PUB",
    '      - fc_benefit_order_result_v1=PUB\n      - fc_marketing_grant_v1=PUB|SUB\n      - "%RETRY%fc_marketing_grant_v1_c=PUB|SUB"',
).replace(
    "      - fc_marketing_order_v1=PUB|SUB",
    "      - fc_marketing_order_v1=PUB|SUB\n      - fc_marketing_grant_v1_c=PUB|SUB",
)
admin = secrets.token_hex(28)
acl += f'''  - accessKey: checkout_admin
    secretKey: "{admin}"
    admin: true
    defaultTopicPerm: PUB|SUB
    defaultGroupPerm: PUB|SUB
'''
(m / "acl").write_text(acl)
script = """umask 077
printf '%s' "$ACL" > ../conf/plain_acl.yml
printf 'accessKey: checkout_admin\nsecretKey: "%s"\n' "$ADMIN" > ../conf/tools.yml
printf 'brokerIP1=127.0.0.1\nlistenPort=21911\nbrokerName=checkout-broker\nbrokerId=0\nmessageDelayLevel=1s 2s 3s 4s 5s 6s 7s 8s 9s 10s 11s 12s 13s 14s 15s 16s 17s 18s\naclEnable=true\nnamesrvAddr=127.0.0.1:9876\n' > ../conf/checkout.conf
exec sh mqbroker -c "$ROCKETMQ_HOME/conf/checkout.conf"
"""
broker = run(
    "broker",
    "--network",
    "container:" + ns,
    "-e",
    "ACL",
    "-e",
    "ADMIN",
    "-e",
    "JAVA_OPT_EXT=-Xms256m -Xmx384m -Xmn128m -XX:MaxDirectMemorySize=256m",
    "--entrypoint",
    "/bin/sh",
    image,
    "-ec",
    script,
    env={**os.environ, "ACL": acl, "ADMIN": admin},
)
time.sleep(8)
for topic in [
    "fc_marketing_grant_v1",
    "fc_order_benefit_cmd_v1",
    "fc_benefit_order_result_v1",
    "fc_payment_order_result_v1",
    "fc_order_payment_cmd_v1",
    "fc_order_stock_cmd_v1",
    "fc_inventory_order_result_v1",
]:
    print(
        cmd(
            "docker",
            "exec",
            broker,
            "sh",
            "mqadmin",
            "updateTopic",
            "-b",
            "127.0.0.1:21911",
            "-n",
            "127.0.0.1:9876",
            "-t",
            topic,
            "-r",
            "2",
            "-w",
            "2",
        )[:92]
    )
