"""Read-only comparison of current MySQL state, latest event and ES documents."""
import argparse
import json
import re
from pathlib import Path

from bootstrap import es, mysql


def source(domain):
    table = {'product': 'product_spu', 'order': 'trade_order'}[domain]
    # Reuse the backfill projection, replacing only the insert and single-key restriction.
    sql = Path(__file__).with_name(domain + '.sql').read_text()
    projection = sql.split('UUID(), ', 1)[1].split(';', 1)[0].replace(', UTC_TIMESTAMP(6)', '', 1)
    projection = re.sub(r' WHERE t.id=@entity|WHERE p.id=@entity ', '', projection)
    snapshot, join = projection.split('\nFROM ', 1)
    key = 'p.id' if domain == 'product' else 't.id'
    query = f"""SELECT s.k, HEX(CAST(s.doc AS CHAR)), x.id, HEX(CAST(x.payload AS CHAR))
        FROM (SELECT {key} k, {snapshot} doc FROM {join.strip().rstrip(';')}) s
        LEFT JOIN search_outbox x ON x.id=(SELECT MAX(id) FROM search_outbox WHERE entity_id=s.k)"""
    counts = mysql(domain, f"SELECT COUNT(*), (SELECT COUNT(*) FROM search_outbox WHERE status<>'SENT') FROM {table}")
    total, pending = map(int, counts.split())
    if pending or total > 10000:
        raise RuntimeError(f'Cannot certify snapshot: total={total}, unsent={pending}')
    expected = {}
    for row in mysql(domain, query).splitlines():
        entity, raw, revision, payload = row.split('\t')
        doc = json.loads(bytes.fromhex(raw))
        if revision == 'NULL' or doc != json.loads(bytes.fromhex(payload)):
            raise RuntimeError(f'Source/event mismatch at entity {entity}')
        doc['revision'] = int(revision)
        if domain == 'product':
            doc['visible'] = bool(doc['visible'])
        expected[doc.get('id') or doc['orderNo']] = doc
    if len(expected) != total:
        raise RuntimeError('Source count changed')
    return expected


def audit(domain, version):
    if not re.fullmatch('v[0-9]+|read', version):
        raise ValueError('Invalid version')
    index = f'fc_{domain}s_{version}'
    expected = source(domain)
    result = es('POST', index + '/_search', dict(size=min(len(expected)+1, 10000),
                                                 track_total_hits=True, version=True))
    if result['timed_out'] or result['_shards']['failed']:
        raise RuntimeError('Incomplete search')
    hits = result['hits']
    actual = {h['_id']: h for h in hits['hits']}
    diff = {k for k in expected.keys() & actual.keys()
            if expected[k] != actual[k]['_source'] or expected[k]['revision'] != actual[k]['_version']}
    missing = len(expected.keys() - actual.keys())
    extra = hits['total']['value'] - len(expected) + missing
    print(index, 'source', len(expected), 'missing', missing, 'extra', extra, 'different', len(diff))
    if missing or extra or diff:
        raise RuntimeError('Index mismatch')


if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('domain', choices=['product', 'order'])
    parser.add_argument('--version', default='read')
    args = parser.parse_args()
    audit(args.domain, args.version)
