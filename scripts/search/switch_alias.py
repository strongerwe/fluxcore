"""Plan a single-domain alias change. Actual switch requires a separate maintenance window."""
import argparse
import re

from audit import audit
from bootstrap import es


def switch(domain, old, new, execute=False):
    if domain not in ('product', 'order') or old == new or not all(
            re.fullmatch('v[0-9]+', value) for value in (old, new)):
        raise ValueError('Invalid alias plan')
    prefix = f'fc_{domain}s_'
    alias = prefix + 'read'
    if set(es('GET', '_alias/' + alias)) != {prefix + old}:
        raise RuntimeError('Unexpected alias state')
    for version in (old, new):
        if execute and es('POST', prefix + version + '/_refresh')['_shards']['failed']:
            raise RuntimeError('Refresh failed')
        audit(domain, version)
    actions = [
        {'remove': {'index': prefix + old, 'alias': alias, 'must_exist': True}},
        {'add': {'index': prefix + new, 'alias': alias}},
    ]
    if not execute:
        print('Dry run', actions)
        return
    result = es('POST', '_aliases', {'actions': actions})
    if not result['acknowledged'] or result.get('errors') or set(es('GET', '_alias/' + alias)) != {prefix + new}:
        raise RuntimeError('Inspect alias before proceeding')
    audit(domain, 'read')


if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('domain', choices=['order', 'product'])
    parser.add_argument('old')
    parser.add_argument('new')
    parser.add_argument('--writes-frozen-and-queues-drained', action='store_true',
                        help='Execute only after authorized freeze, drain and dead-letter inspection')
    args = parser.parse_args()
    switch(args.domain, args.old, args.new, args.writes_frozen_and_queues_drained)
