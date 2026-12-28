"""BUG-013 专用的本机隔离依赖，使用一次性凭据和独立回环端口。"""
import contextlib
import os
import pathlib
import re
import secrets
import select
import socket
import socketserver
import subprocess
import tempfile
import threading
import time

GRANT = 'fc_marketing_grant_v1'
ORDER = 'fc_order_benefit_cmd_v1'
RESULT = 'fc_benefit_order_result_v1'
GROUP = GRANT + '_c'
ORDER_GROUP = 'fc_marketing_order_v1'
IMAGE = 'apache/rocketmq:5.3.2'
DB = 'day3_marketing_test'
HOST = '127.0.0.1'


def run(*args, data=None, timeout=20, **env):
    p = subprocess.run(args, input=data, capture_output=True, text=True,
                       timeout=timeout, env={**os.environ, **env})
    if p.returncode:
        raise RuntimeError(f'{args[:2]} failed ({p.returncode})')
    return (p.stdout or p.stderr).strip()


class Forward(socketserver.BaseRequestHandler):
    """保留 TCP 连接，模拟数据双向中断。管理查询从容器内直连。"""
    def handle(self):
        try:
            with socket.create_connection((HOST, self.server.target), 3) as upstream:
                upstream.settimeout(5)
                self.request.settimeout(5)
                while True:
                    ready, _, _ = select.select([self.request, upstream], [], [], 1)
                    for source in ready:
                        data = source.recv(65536)
                        if not data:
                            return
                        if not self.server.blocked.is_set():
                            dest = self.request if source is upstream else upstream
                            dest.sendall(data)
        except OSError:
            # 节点停止时可能收到 RST，关闭配对连接。
            self.request.close()


class Lab(contextlib.ExitStack):
    def __init__(self):
        super().__init__()
        self.ids = {}
        self.blocked = threading.Event()

    def checked(self, name):
        cid = self.ids[name]
        actual = run('docker', 'inspect', '-f', '{{.Name}}', cid)
        if actual != '/fluxcore-bug13-' + name:
            raise RuntimeError('container identity mismatch')
        return cid

    def start(self, name, *args, **env):
        cid = run('docker', 'run', '--pull=never', '--rm', '-d', '--name',
                  'fluxcore-bug13-' + name, *args, **env)
        if not re.fullmatch('[0-9a-f]{64}', cid):
            raise RuntimeError('invalid container id')
        self.ids[name] = cid
        self.callback(lambda: run('docker', 'stop', '-t', '4', self.checked(name)))

    def port(self, name, port):
        addr = run('docker', 'port', self.checked(name), f'{port}/tcp')
        if not re.fullmatch(r'127\.0\.0\.1:\d+', addr):
            raise RuntimeError('unexpected mapping')
        return int(addr.split(':')[1])

    def sql(self, query, database=DB):
        return run('docker', 'exec', '-i', self.checked('mysql'), 'sh', '-ec',
                   'export MYSQL_PWD="$MYSQL_ROOT_PASSWORD"; exec mysql -NBr -uroot -h127.0.0.1 "$@"',
                   'sh', *([database] if database else []), data=query+'\n', timeout=6)

    def admin(self, command, *args):
        return run('docker', 'exec', self.checked('broker'), 'sh', 'mqadmin',
                   command, '-n', HOST+':9876', *args, timeout=14)

    def setup(self):
        self.root = pathlib.Path(self.enter_context(tempfile.TemporaryDirectory()))
        self.settings = self.root / 'marketing.properties'
        self.start('mysql', '-p', HOST+'::3306', '--tmpfs', '/var/lib/mysql:rw,size=1g',
                   '-e', 'MYSQL_ROOT_PASSWORD', 'mysql:8.4', MYSQL_ROOT_PASSWORD=secrets.token_hex(32))
        redis = secrets.token_hex(24)
        self.start('redis', '-p', HOST+'::6379', '-e', 'REDISCLI_AUTH', 'redis:7.4-alpine',
                   'sh', '-ec', 'exec redis-server --requirepass "$REDISCLI_AUTH"', REDISCLI_AUTH=redis)
        self.start('ns', '-p', HOST+'::9876', '-p', HOST+'::11911', '-p', HOST+'::11909',
                   IMAGE, 'sh', 'mqnamesrv')
        for port in (11909, 11911):
            server = self.enter_context(socketserver.ThreadingTCPServer((HOST, port), Forward))
            server.daemon_threads = True
            server.target = self.port('ns', port)
            server.blocked = self.blocked
            threading.Thread(target=server.serve_forever, daemon=True).start()
            self.callback(server.shutdown)
        key, admin, pw = (secrets.token_hex(28) for _ in range(3))
        acl = f"""globalWhiteRemoteAddresses: []
accounts:
  - accessKey: checkout_marketing
    secretKey: "{key}"
    admin: false
    defaultTopicPerm: DENY
    defaultGroupPerm: DENY
    topicPerms:
      - {GRANT}=PUB|SUB
      - {ORDER}=SUB
      - {RESULT}=PUB
      - "%RETRY%{GROUP}=PUB|SUB"
      - "%RETRY%{ORDER_GROUP}=PUB|SUB"
    groupPerms:
      - {GROUP}=PUB|SUB
      - {ORDER_GROUP}=PUB|SUB
  - accessKey: checkout_admin
    secretKey: "{admin}"
    admin: true
    defaultTopicPerm: PUB|SUB
    defaultGroupPerm: PUB|SUB
"""
        script = """umask 077
printf '%s' "$ACL" > ../conf/plain_acl.yml
printf 'accessKey: checkout_admin\nsecretKey: "%s"\n' "$ADMIN" > ../conf/tools.yml
printf 'brokerIP1=127.0.0.1\nlistenPort=11911\nbrokerName=checkout-broker\nbrokerId=0\naclEnable=true\nnamesrvAddr=127.0.0.1:9876\n' > ../conf/checkout.conf
exec sh mqbroker -c "$ROCKETMQ_HOME/conf/checkout.conf"
"""
        self.start('broker', '--network', 'container:'+self.checked('ns'), '-e', 'ACL', '-e', 'ADMIN',
                   '-e', 'JAVA_OPT_EXT=-Xms256m -Xmx384m -Xmn128m -XX:MaxDirectMemorySize=256m',
                   '--entrypoint', '/bin/sh', IMAGE, '-ec', script, ACL=acl, ADMIN=admin)
        for _ in range(50):
            try:
                if self.sql('SELECT 1', '') == '1':
                    break
            except RuntimeError:
                pass
            time.sleep(1)
        else:
            raise RuntimeError('mysql readiness')
        self.sql(f"CREATE DATABASE {DB}; CREATE USER 'mk'@'%' IDENTIFIED BY '{pw}'; "
                 f"GRANT SELECT,INSERT,UPDATE,DELETE ON {DB}.* TO 'mk'@'%';", '')
        for f in sorted(pathlib.Path('fluxcore-marketing/src/main/resources/db/migration').glob('V*.sql')):
            self.sql(f.read_text())
        self.url = f"jdbc:mysql://{HOST}:{self.port('mysql',3306)}/{DB}?sslMode=REQUIRED&connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true"
        self.settings.write_text(f"""spring.datasource.url={self.url}
spring.datasource.username=mk
spring.datasource.password={pw}
spring.data.redis.port={self.port('redis',6379)}
spring.data.redis.password={redis}
fluxcore.mq.port={self.port('ns',9876)}
fluxcore.mq.key=checkout_marketing
fluxcore.mq.secret={key}
""")
        time.sleep(7)
        for topic in (GRANT, ORDER, RESULT):
            if 'success' not in self.admin('updateTopic', '-b', HOST+':11911', '-t', topic, '-r', '2', '-w', '2').lower():
                raise RuntimeError('topic setup')
        print('ready', self.sql('select version()'), IMAGE, flush=True)
