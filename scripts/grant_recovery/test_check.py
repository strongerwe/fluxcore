"""离线验证恢复判据，避免把空响应、旧连接和在途记录当成成功。"""
import unittest
from unittest.mock import Mock, patch

from check import GROUP, GRANT, connections, observe, progress


class RecoveryChecks(unittest.TestCase):
    def setUp(self):
        self.lab = Mock()

    def test_empty_and_offline(self):
        self.lab.admin.return_value = ''
        with self.assertRaises(RuntimeError):
            connections(self.lab, GROUP)
        offline = f'CODE: 206  DESC: the consumer group[{GROUP}] not online'
        self.lab.admin.side_effect = [offline, '']
        with self.assertRaises(RuntimeError):
            connections(self.lab, GROUP)
        self.lab.admin.side_effect = [offline, 'checkout-broker']
        self.assertEqual([], connections(self.lab, GROUP))

    def test_duplicate_client_id_is_two_channels(self):
        self.lab.admin.return_value = ('host@old host:111 JAVA V5\nhost@old host:222 JAVA V5\n'
                                       'Below is subscription:')
        self.assertEqual(['old', 'old'], connections(self.lab, GROUP))

    def test_incomplete_or_inflight(self):
        row = f'{GRANT} checkout-broker 0 50 50 0 0'
        self.lab.admin.return_value = row
        self.assertFalse(progress(self.lab, GRANT, GROUP))
        self.lab.admin.return_value = (row + '\n' + row.replace('broker 0', 'broker 1')
                                       + '\nConsume Diff Total: 0\nConsume Inflight Total: 0')
        self.assertTrue(progress(self.lab, GRANT, GROUP))
        self.lab.admin.return_value = self.lab.admin.return_value.replace('50 50 0 0', '50 50 0 1')
        self.assertFalse(progress(self.lab, GRANT, GROUP))

    def test_late_success_is_failure(self):
        child = Mock()
        child.poll.return_value = None
        with (patch('check.NOW', side_effect=[59, 59, 61, 61]),
              patch('check.connections', return_value=['active']),
              patch('check.progress', return_value=True),
              patch('check.assigned', return_value=('active', ['0', '1'])),
              patch('check.granted', return_value=100)):
            with self.assertRaisesRegex(RuntimeError, 'timeout'):
                observe(self.lab, [child], 'batch', 0, 60)
