import unittest

from run import LIMIT, WINDOW, audit, percentile


class BenchmarkTests(unittest.TestCase):
    def test_same_millisecond_grants_are_distinct(self):
        self.assertEqual(1, audit(dict.fromkeys(range(LIMIT + 1), 0), LIMIT + 1))

    def test_oldest_expires_exactly_at_window_boundary(self):
        grants = {LIMIT: WINDOW, **dict.fromkeys(range(LIMIT), 0)}
        self.assertEqual(0, audit(grants, LIMIT + 1))
        grants[LIMIT] -= 1
        self.assertEqual(1, audit(grants, LIMIT + 1))

    def test_incomplete_capture_never_passes(self):
        with self.assertRaises(RuntimeError):
            audit({"only": 15}, 2)

    def test_nearest_rank_includes_tail(self):
        self.assertEqual(2, percentile([1, 2, 3, 4], 50))
        self.assertEqual(4, percentile([1, 2, 3, 4], 99))
