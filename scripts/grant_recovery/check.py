"""从项目根目录执行 python3 -u scripts/grant_recovery/check.py。"""
import argparse
import datetime
import json
import os
import pathlib
import re
import socket
import subprocess
import time
import urllib.request
import uuid
from concurrent.futures import ThreadPoolExecutor

from lab import Lab, HOST, GROUP, GRANT, ORDER, ORDER_GROUP, run

NOW = time.monotonic
SWITCH = '-Dcom.rocketmq.remoting.client.closeSocketIfTimeout=false'


def require(ok, message):
    if not ok:
        raise RuntimeError(message)


def stop(*processes):
    for p in processes:
        if p.poll() is None:
            p.terminate()
    for p in processes:
        try:
            p.wait(timeout=25)
        except subprocess.TimeoutExpired:
            p.kill()
            p.wait()
            raise


def start(lab, candidate, count=1):
    children = []
    for _ in range(count):
        with socket.create_server((HOST, 0)) as sock:
            port = sock.getsockname()[1]
        home = lab.root / str(port)
        home.mkdir()
        jar, = pathlib.Path('fluxcore-marketing/target').glob('*SNAPSHOT.jar')
        env = {k: os.environ[k] for k in ('HOME', 'PATH', 'JAVA_HOME', 'LANG') if k in os.environ}
        env.update(SPRING_PROFILES_ACTIVE='marketing-local', SERVER_PORT=str(port), SERVER_ADDRESS=HOST,
                   FLUXCORE_MARKETING_SETTINGS=str(lab.settings), SPRING_DATASOURCE_URL=lab.url)
        args = ['java', '-Xmx240m', '-XX:ActiveProcessorCount=3', f'-Duser.home={home}']
        if candidate:
            args.append(SWITCH)
        with (home / 'app.log').open('w') as log:
            p = subprocess.Popen([*args, '-jar', str(jar)], env=env, stdout=log, stderr=subprocess.STDOUT)
        lab.callback(stop, p)
        p.home = home
        children.append((p, port))
    until = NOW()+30
    http = urllib.request.build_opener(urllib.request.ProxyHandler({}))
    for p, port in children:
        while NOW() < until and p.poll() is None:
            try:
                with http.open(f'http://{HOST}:{port}/actuator/health', timeout=1) as reply:
                    if json.load(reply)['status'] == 'UP':
                        break
            except OSError:
                pass
            time.sleep(.4)
        else:
            errors = re.findall(r'(?:Caused by: |Exception: )([\w.]+)', (p.home/'app.log').read_text())
            raise RuntimeError(f'startup {p.poll()} {errors[-4:]}')
    return [p for p, _ in children]


def seed(lab):
    key = str(uuid.uuid4())
    lab.sql(f"""SET @t=utc_timestamp(6);SET @k='{key}';
 INSERT INTO campaign(id,kind,title,stage,start_at,end_at,quota,queued,issued,rule_version,creator_id,editor_id,created_at,updated_at,product_id,sku_id,sale_cent)
 VALUES(@k,'FLASH','recovery','STOPPED',@t-interval 1 day,@t+interval 1 day,100,100,0,1,1,1,@t,@t,1,1,1);
 INSERT INTO claim(id,campaign_id,customer_id,state,token,epoch,trace_id,accepted_at)
 WITH RECURSIVE seq(i) AS (SELECT 1 UNION ALL SELECT i+1 FROM seq WHERE i<100)
 SELECT uuid(),@k,i,'QUEUED',uuid(),1,uuid(),@t-interval 4 minute FROM seq;
 INSERT INTO marketing_outbox(event_id,aggregate_id,event_type,envelope,status,attempts,due_at,created_at)
 SELECT id,id,'GrantBenefit',json_object('eventId',id,'eventType','GrantBenefit','aggregateId',id,'aggregateVersion',1,'schemaVersion',1,'traceId',trace_id,'occurredAt',date_format(accepted_at,'%Y-%m-%dT%H:%i:%sZ'),'payload',json_object('claimId',id,'campaignId',@k,'customerId',cast(customer_id as char))),
 'PENDING',0,@t,accepted_at FROM claim WHERE campaign_id=@k;""")
    return key


def granted(lab, key):
    return int(lab.sql(f"""SELECT count(*) FROM claim c
        WHERE c.campaign_id='{key}' AND c.state='GRANTED'
        AND (SELECT count(*) FROM marketing_outbox WHERE aggregate_id=c.id AND status='SENT' AND event_id=c.id)=1
        AND (SELECT count(*) FROM marketing_inbox WHERE aggregate_id=c.id AND event_id=c.id)=1
        AND (SELECT count(*) FROM benefit WHERE claim_id=c.id AND customer_id=c.customer_id)=1"""))


def connections(lab, group):
    output = lab.admin('consumerConnection', '-g', group)
    if f'CODE: 206  DESC: the consumer group[{group}] not online' in output:
        require('checkout-broker' in lab.admin('clusterList'), 'broker unavailable')
        return []
    ids = re.findall(r'@(\S+)\s+\S+:\d+\s+JAVA', output)
    require(ids and 'Below is subscription' in output, 'invalid connection report')
    return sorted(ids)


def progress(lab, topic, group):
    output = lab.admin('consumerProgress', '-g', group)
    rows = [line.split() for line in output.splitlines() if line.startswith(topic+' ')]
    if sorted(row[2] for row in rows) != ['0', '1']:
        print('missing offsets', topic, len(rows), 'admin error', 'Exception' in output)
        return False
    return (all(int(r[3]) == int(r[4]) and r[5:7] == ['0','0'] for r in rows)
            and 'Consume Inflight Total: 0' in output and 'Consume Diff Total: 0' in output)


def assigned(p, topic):
    log = p.home/'logs/rocketmqlogs/rocketmq_client.log'
    if not log.exists():
        return '', []
    lines = [s for s in log.read_text(errors='replace').splitlines()
             if f'topic={topic}, clientId=' in s and 'rebalanceResultSet=' in s]
    if not lines:
        return '', []
    last = lines[-1]
    return last.split('clientId=')[1].split(',')[0].split('@')[-1], re.findall(r'queueId=(\d+)', last)


def observe(lab, children, key, begin, limit, order=None, control=False):
    channels = [(GRANT, GROUP)]
    if order:
        channels.append((ORDER, ORDER_GROUP))
    deadline = begin + (180 if control else limit)
    while NOW() < deadline:
        stamp = NOW()
        with ThreadPoolExecutor(4) as pool:
            checks = [(topic, pool.submit(connections, lab, group),
                       pool.submit(progress, lab, topic, group)) for topic, group in channels]
        good = True
        summary = []
        for topic, members, offsets in checks:
            ids = members.result()
            ownership = [assigned(p, topic) for p in children]
            queues = sorted(q for _, part in ownership for q in part)
            drained = offsets.result()
            summary.append((len(ids), len(set(ids)), queues, drained))
            good &= (len(set(ids)) == len(children) and ids == sorted(i for i, _ in ownership)
                     and queues == ['0', '1'] and all(part for _, part in ownership) and drained)
        total = granted(lab, key)
        good &= total == 100 and all(p.poll() is None for p in children)
        if order:
            good &= held(lab, order)
        elapsed = NOW()-begin
        print(round(elapsed, 2), summary, total, good, flush=True)
        if good:
            require(NOW() <= deadline, 'observation timeout')
            if elapsed > limit:
                print('FAIL at', limit, 'late recovery in control')
            return
        time.sleep(max(0, stamp+5-NOW()))
    raise RuntimeError('recovery timeout')


def basic(lab, candidate, mode):
    print('case', candidate, mode, flush=True)
    pair = start(lab, candidate, 2)
    observe(lab, pair, seed(lab), NOW(), 40)
    if mode == 'shrink':
        stop(pair[1])
        one = pair[:1]
        begin = NOW()
    else:
        if mode in ('pause', 'wait'):
            run('docker', 'pause', lab.checked('broker'))
            try:
                time.sleep(17)
            finally:
                run('docker', 'unpause', lab.checked('broker'))
        begin = NOW()
        stop(*pair)
        if mode == 'wait':
            while NOW()-begin < 165:
                stamp = NOW()
                ids = connections(lab, GROUP)
                print('wait', round(NOW()-begin, 2), len(ids))
                if not ids:
                    break
                time.sleep(max(0, stamp+5-NOW()))
            else:
                raise RuntimeError('old members retained')
        one = start(lab, candidate)
        if mode == 'replace':
            begin = NOW()
    print('ready after', round(NOW()-begin, 2))
    limit = {'wait':180, 'pause':60}.get(mode, 30)
    observe(lab, one, seed(lab), begin, limit, control=mode=='pause' and not candidate)
    stop(*one)


def send_hold(lab, key):
    benefit = lab.sql(f"SELECT id FROM benefit WHERE campaign_id='{key}' AND customer_id=1")
    uuid.UUID(benefit)
    no = 'FC'+uuid.uuid4().hex.upper()
    now = datetime.datetime.now(datetime.timezone.utc)
    event = dict(eventId=str(uuid.uuid4()), eventType='HoldBenefit', aggregateId=no,
                 aggregateVersion=1, schemaVersion=1, traceId=str(uuid.uuid4()), occurredAt=now.isoformat(),
                 payload=dict(orderNo=no, benefitId=benefit, campaignId=key, customerId='1',
                              ruleVersion='1', source='DIRECT', skuId='1', quantity=1, subtotalCent=2,
                              discountCent=1, amountCent=1, holdUntil=(now+datetime.timedelta(minutes=4)).isoformat()))
    for _ in range(2):
        ack = lab.admin('sendMessage', '-t', ORDER, '-p', json.dumps(event, separators=(',', ':')))
        require('SEND_OK' in ack, 'order command failed')
    return no


def held(lab, no):
    return lab.sql(f"""SELECT count(*) FROM benefit_binding d
        JOIN benefit b ON b.id=d.benefit_id AND b.holder_order_no=d.order_no
        JOIN marketing_inbox i ON i.event_id=d.hold_command_id AND i.aggregate_id=d.order_no
        JOIN marketing_outbox o ON o.aggregate_id=d.order_no AND o.event_type='BenefitHeld'
        WHERE d.order_no='{no}' AND d.state='HELD' AND d.version=1 AND b.state='LOCKED'
        AND i.event_type='HoldBenefit' AND o.status='SENT'""") == '1'


def outage(lab):
    one = start(lab, True)
    warm = seed(lab)
    observe(lab, one, warm, NOW(), 40)
    print('blocking both directions')
    lab.blocked.set()
    try:
        begin = NOW()
        key = seed(lab)
        order = send_hold(lab, warm)
        while True:
            count = granted(lab, key)
            require(not count and not held(lab, order), 'unexpected delivery during outage')
            if NOW()-begin >= 65:
                break
            time.sleep(5)
        print('blocked', round(NOW()-begin, 2), 'seconds')
    finally:
        lab.blocked.clear()
    observe(lab, one, key, NOW(), 60, order)
    stop(*one)
    print('rollback to default')
    next_key = seed(lab)
    next_order = send_hold(lab, key)
    restored = start(lab, False)
    observe(lab, restored, next_key, NOW(), 60, next_order)
    require(held(lab, order) and granted(lab, key) == 100, 'rollback changed facts')
    stop(*restored)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('cases', nargs='+', choices=['normal','candidate','control','wait','outage'])
    cases = parser.parse_args().cases
    os.umask(0o077)
    with Lab() as lab:
        lab.setup()
        for case in cases:
            if case == 'normal':
                for flag in (False, True):
                    for mode in ('shrink','replace'):
                        basic(lab, flag, mode)
            elif case == 'candidate':
                for _ in range(3):
                    basic(lab, True, 'pause')
            elif case == 'outage':
                outage(lab)
            else:
                basic(lab, False, 'pause' if case == 'control' else 'wait')


if __name__ == '__main__':
    main()
