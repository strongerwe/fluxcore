import unittest
from unittest.mock import patch, call

from switch_alias import switch


class AliasTest(unittest.TestCase):
    @patch('switch_alias.audit')
    @patch('switch_alias.es')
    def test_no_write_by_default(self, es, audit):
        es.return_value = {'fc_orders_v1': {}}
        switch('order', 'v1', 'v2')
        es.assert_called_once_with('GET', '_alias/fc_orders_read')
        self.assertEqual(audit.call_count, 2)

    @patch('switch_alias.audit')
    @patch('switch_alias.es')
    def test_difference_blocks_switch(self, es, audit):
        es.side_effect = [{'fc_orders_v1': {}}, {'_shards': {'failed': 0}}, {'_shards': {'failed': 0}}]
        audit.side_effect = [None, RuntimeError('Missing document')]
        with self.assertRaisesRegex(RuntimeError, 'Missing'):
            switch('order', 'v1', 'v2', True)
        self.assertFalse(any(c.args[1] == '_aliases' for c in es.call_args_list))

    @patch('switch_alias.audit')
    @patch('switch_alias.es')
    def test_atomic_forward_and_reverse(self, es, audit):
        for old, new in [('v1', 'v2'), ('v2', 'v1')]:
            es.reset_mock()
            es.side_effect = [{'fc_orders_' + old: {}}, {'_shards': {'failed': 0}},
                              {'_shards': {'failed': 0}}, {'acknowledged': True}, {'fc_orders_' + new: {}}]
            switch('order', old, new, True)
            self.assertEqual(es.call_args_list[3], call('POST', '_aliases', {'actions': [
                {'remove': {'index': 'fc_orders_' + old, 'alias': 'fc_orders_read', 'must_exist': True}},
                {'add': {'index': 'fc_orders_' + new, 'alias': 'fc_orders_read'}}]}))
            audit.assert_called_with('order', 'read')
