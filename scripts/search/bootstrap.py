"""Local-only search provisioning helpers. Never print credentials or documents."""
import json
import re
import subprocess
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]


def compose(service, command, data=''):
    return subprocess.run(['docker', 'compose', 'exec', '-T', service, 'sh', '-ec', command],
                          cwd=ROOT, text=True, input=data, stdout=subprocess.PIPE, check=True).stdout.strip()


def mysql(domain, sql):
    if domain not in ('order', 'product'):
        raise ValueError(domain)
    return compose('mysql', 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql --default-character-set=utf8mb4 -NBr fluxcore_'+domain,
                   "SET time_zone='+00:00';\n"+sql)


def es(method, path, data=None):
    if method not in ('PUT','POST','GET') or not re.fullmatch(r'[a-z0-9_/.*?=&-]+',path):
        raise ValueError(path)
    cmd = 'curl --fail --silent --show-error -u "elastic:$ELASTIC_PASSWORD" -X '+method+' "http://127.0.0.1:9200/'+path+'"'
    if data is not None:
        cmd += ' -H "Content-Type: application/json" --data-binary @-'
    return json.loads(compose('elasticsearch',cmd, json.dumps(data) if data is not None else ''))


def create(domain, version, first=False):
    if domain not in ('order','product') or not re.fullmatch('v[0-9]+',version):
        raise ValueError('Invalid target')
    name = 'fc_'+domain+'s_'
    text = dict(type='text',analyzer='cjk',fields={'single':dict(type='text',analyzer='standard'),
                                                 'raw':dict(type='keyword')})
    kw = dict(type='keyword')
    fields = (dict(id=kw,name=text,brandId=kw,categoryId=kw,minPriceCent=dict(type='long'),visible=dict(type='boolean'))
              if domain=='product' else dict(orderNo=kw,ownerId=kw,status=kw,names=text,createdAt=dict(type='date')))
    fields['revision'] = dict(type='long')
    config = dict(settings=dict(number_of_shards=1,number_of_replicas=0), mappings=dict(dynamic='strict',properties=fields))
    if first:
        if es('GET','_alias').items() and any(name+'read' in row['aliases'] for row in es('GET','_alias').values()):
            raise RuntimeError('Existing alias')
        config['aliases'] = {name+'read':{}}
    if not es('PUT',name+version,config)['acknowledged']:
        raise RuntimeError('Index creation failed')


def backfill(domain):
    sql = Path(__file__).with_name(domain+'.sql').read_text()
    table = {'order':'trade_order','product':'product_spu'}[domain]
    last = 0
    while True:
        ids = mysql(domain,f'SELECT id FROM {table} WHERE id>{last} ORDER BY id LIMIT 100').splitlines()
        if not ids:
            return
        mysql(domain,''.join(f'SET @entity={int(key)};\n'+sql for key in ids))
        last = int(ids[-1])
        print(domain,'checkpoint',last)


if __name__ == '__main__':
    import argparse
    parser = argparse.ArgumentParser()
    parser.add_argument('action',choices=['create','backfill'])
    parser.add_argument('domain',choices=['product','order'])
    parser.add_argument('--version',default='v1')
    parser.add_argument('--first',action='store_true')
    args = parser.parse_args()
    if args.action=='create':
        create(args.domain,args.version,args.first)
    else:
        backfill(args.domain)
