"""Run the projection retry test against a disposable, loopback-only RocketMQ pair."""
import os
import secrets
import subprocess
import time
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
IMAGE = 'apache/rocketmq:5.3.2'
SECRET = secrets.token_hex(24)
ENV = dict(os.environ, FC_SEARCH_DRILL_SECRET=SECRET)
containers = []


def docker(*args):
    return subprocess.check_output(['docker', *args], text=True, env=ENV).strip()


def start(*args):
    cid = docker('run', '--pull=never', '--rm', '-d', *args)
    containers.append(cid)
    return cid


def main():
    namesrv = start('-p', '127.0.0.1:29876:9876', '-p', '127.0.0.1:21911:21911',
                    '-p', '127.0.0.1:21909:21909', IMAGE, 'sh', 'mqnamesrv')
    broker = start('--network', 'container:' + namesrv, '-e', 'FC_SEARCH_DRILL_SECRET',
                   '-e', 'JAVA_OPT_EXT=-Xms256m -Xmx384m -Xmn128m -XX:MaxDirectMemorySize=256m',
                   '--entrypoint', '/bin/sh', IMAGE, '-ec', '''
umask 077
cat > ../conf/plain_acl.yml <<EOF
globalWhiteRemoteAddresses: []
accounts:
  - accessKey: search_drill
    secretKey: "$FC_SEARCH_DRILL_SECRET"
    admin: true
    defaultTopicPerm: PUB|SUB
    defaultGroupPerm: PUB|SUB
EOF
printf 'accessKey: search_drill\nsecretKey: "%s"\n' "$FC_SEARCH_DRILL_SECRET" > ../conf/tools.yml
printf 'brokerIP1=127.0.0.1\nlistenPort=21911\nbrokerName=search-drill\nbrokerId=0\naclEnable=true\nnamesrvAddr=127.0.0.1:9876\n' > ../conf/search.conf
exec sh mqbroker -c "$ROCKETMQ_HOME/conf/search.conf"
''')
    time.sleep(10)

    def admin(cmd, *args):
        return docker('exec', broker, 'sh', 'mqadmin', cmd, '-n', '127.0.0.1:9876', *args)

    admin('updateTopic', '-b', '127.0.0.1:21911', '-t', 'fc_search_drill', '-r', '1', '-w', '1')
    subprocess.run(['mvn', '-o', '-pl', 'fluxcore-search', '-am', 'test',
                    '-Dtest=ProjectionRecoveryTest', '-Dsurefire.failIfNoSpecifiedTests=false'],
                   cwd=ROOT, env=ENV, check=True)
    stats = admin('topicStatus', '-t', '%DLQ%fc_search_drill_c')
    rows = [line.split() for line in stats.splitlines() if line.startswith('search-drill')]
    if sum(int(row[3]) - int(row[2]) for row in rows) != 1:
        raise RuntimeError('Expected exactly one isolated dead letter')
    print('PASS: initial failure, 5 retries, 1 dead letter, newer snapshot accepted')


if __name__ == '__main__':
    try:
        main()
    finally:
        for container in reversed(containers):
            subprocess.run(['docker', 'stop', '-t', '3', container], check=False)
