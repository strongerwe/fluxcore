"""Run real alias switches only inside disposable, network-isolated MySQL and ES."""
import json
import os
import secrets
import subprocess
import time
from concurrent.futures import ThreadPoolExecutor
from unittest.mock import patch

import bootstrap
from bootstrap import ROOT, es, mysql, create, backfill
from switch_alias import switch
from audit import audit

containers = {}


def launch(name, image, password_key, *args):
    containers[name] = subprocess.check_output([
        'docker', 'run', '-d', '--rm', '--pull=never', '--network=none', '--hostname=localhost', '-e', password_key,
        *args, image], text=True, env=dict(os.environ, **{password_key: secrets.token_hex(24)})).strip()


def isolated(service, command, data=''):
    return subprocess.run(['docker', 'exec', '-i', containers[service], 'sh', '-ec', command],
                          input=data, text=True, stdout=subprocess.PIPE, check=True).stdout.strip()


def setup():
    launch('mysql', 'mysql:8.4', 'MYSQL_ROOT_PASSWORD')
    launch('elasticsearch', 'elasticsearch:8.19.26', 'ELASTIC_PASSWORD',
           '-e', 'network.host=127.0.0.1', '-e', 'http.host=127.0.0.1',
           '-e', 'discovery.type=single-node', '-e', 'ES_JAVA_OPTS=-Xms512m -Xmx512m',
           '-e', 'xpack.security.enabled=true', '-e', 'xpack.security.autoconfiguration.enabled=false')
    for _ in range(90):
        try:
            isolated('mysql', 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -h127.0.0.1 -e "SELECT 1" 2>/dev/null')
            isolated('elasticsearch', 'curl -fs -u "elastic:$ELASTIC_PASSWORD" http://127.0.0.1:9200/')
            break
        except subprocess.CalledProcessError:
            for name, cid in containers.items():
                if subprocess.call(['docker','inspect',cid],stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL):
                    raise RuntimeError(name+' exited during startup')
            time.sleep(1)
    else:
        raise RuntimeError('Fixtures did not start')
    isolated('mysql', 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql',
             'CREATE DATABASE fluxcore_product; CREATE DATABASE fluxcore_order;')
    mysql('product', """
        CREATE TABLE product_spu(id BIGINT PRIMARY KEY,name VARCHAR(50),brand_id BIGINT,category_id BIGINT,status VARCHAR(20));
        CREATE TABLE product_sku(id BIGINT PRIMARY KEY,spu_id BIGINT,enabled INT,price_cent INT);
        CREATE TABLE product_audit(target_id BIGINT,target_type VARCHAR(20));
        INSERT INTO product_spu VALUES(1,'蓝牙耳机',1,1,'ONLINE');
        INSERT INTO product_sku VALUES(1,1,1,100),(2,1,1,200);
    """)
    mysql('order', """
        CREATE TABLE trade_order(id BIGINT PRIMARY KEY,order_no VARCHAR(40),customer_id BIGINT,status VARCHAR(20),created_at DATETIME(6));
        CREATE TABLE order_line(order_id BIGINT,name VARCHAR(50));
        CREATE TABLE order_outbox(order_no VARCHAR(40),event_type VARCHAR(40));
        INSERT INTO trade_order VALUES(1,CONCAT('FC',REPEAT('A',32)),1,'PENDING_PAYMENT',UTC_TIMESTAMP(6));
        INSERT INTO order_line VALUES(1,'蓝牙耳机');
    """)
    for domain, v in [('product', 2), ('order', 4)]:
        mysql(domain, (ROOT/f'fluxcore-{domain}/src/main/resources/db/migration/V{v}__search_outbox.sql').read_text())
        create(domain, 'v1', True)
        create(domain, 'v2')
        backfill(domain)
        project(domain, ['v1'])


def project(domain, versions):
    # Simulate delivery, preserving the real SQL snapshot and ES external version condition.
    rows = mysql(domain, "SELECT id, HEX(CAST(payload AS CHAR)) FROM search_outbox WHERE status='PENDING' ORDER BY id")
    for row in rows.splitlines():
        revision, raw = row.split('\t')
        doc = json.loads(bytes.fromhex(raw))
        doc['revision'] = int(revision)
        if domain == 'product':
            doc['visible'] = bool(doc['visible'])
        key = doc.get('id') or doc['orderNo']
        # Bootstrap restricts path characters. Order numbers require uppercase, sent as bulk metadata.
        for version in versions:
            index = f'fc_{domain}s_{version}'
            meta = {'index': {'_index': index, '_id': key,
                              'version_type': 'external', 'version': int(revision)}}
            result = isolated('elasticsearch',
                              'curl -fs -u "elastic:$ELASTIC_PASSWORD" -H "Content-Type: application/x-ndjson" '
                              '--data-binary @- http://127.0.0.1:9200/_bulk',
                              json.dumps(meta)+'\n'+json.dumps(doc)+'\n')
            if json.loads(result)['errors']:
                raise RuntimeError('Bulk indexing failed')
        mysql(domain, f"UPDATE search_outbox SET status='SENT' WHERE id={int(revision)}")
    for version in versions:
        es('POST', f'fc_{domain}s_{version}/_refresh')


def mutate(domain):
    if domain == 'product':
        mysql(domain, """START TRANSACTION;
            UPDATE product_spu SET status='OFFLINE' WHERE id=1;
            INSERT INTO product_audit VALUES(1,'SPU'); COMMIT;""")
    else:
        mysql(domain, """START TRANSACTION;
            UPDATE trade_order SET status='PAID' WHERE id=1;
            INSERT INTO trade_order VALUES(2,CONCAT('FC',REPEAT('B',32)),2,'CREATING',UTC_TIMESTAMP(6));
            INSERT INTO order_line VALUES(2,'蓝牙耳机');
            INSERT INTO order_outbox VALUES(CONCAT('FC',REPEAT('B',32)),'ReserveInventory'); COMMIT;""")


def run():
    setup()
    versions = ['v1', 'v2']
    for domain in ['product', 'order']:
        try:
            switch(domain, 'v1', 'v2', True)
        except RuntimeError as exc:
            if str(exc) != 'Index mismatch':
                raise
        else:
            raise AssertionError('Missing target was allowed')
        assert list(es('GET', f'_alias/fc_{domain}s_read')) == [f'fc_{domain}s_v1']
        if domain == 'product':
            mysql(domain, """START TRANSACTION;
                SELECT id FROM product_spu WHERE id=1 FOR UPDATE;
                UPDATE product_sku SET enabled=0 WHERE id=1;
                INSERT INTO product_audit VALUES(1,'SPU'); COMMIT;""")
            project(domain, versions)
            assert es('GET','fc_products_read/_doc/1')['_source']['minPriceCent'] == 200
        with ThreadPoolExecutor(2) as pool:
            fill = pool.submit(backfill, domain)
            change = pool.submit(mutate, domain)
            fill.result()
            change.result()
        project(domain, versions)
        switch(domain, 'v1', 'v2', True)
        if domain == 'product':
            assert not es('GET', 'fc_products_read/_doc/1')['_source']['visible']
        else:
            assert es('POST','fc_orders_read/_count', {'query':{'term':{'status':'PAID'}}})['count'] == 1
        switch(domain, 'v2', 'v1', True)
        audit(domain, 'read')
        print(domain, 'PASS missing blocked, concurrent rebuild, switch and rollback')


if __name__ == '__main__':
    try:
        with patch.object(bootstrap, 'compose', isolated):
            run()
    finally:
        for cid in reversed(list(containers.values())):
            subprocess.run(['docker', 'stop', '-t', '5', cid], check=False)
