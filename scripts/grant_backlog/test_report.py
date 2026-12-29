import unittest
from report import TAGS, compare, percentile


class GateTests(unittest.TestCase):
    def setUp(self):
        self.rows = []
        for tag in TAGS:
            row = dict(group=tag, drain_s=100)
            for kind in ("claim", "order", "preview"):
                for suffix in ("", "Overlap"):
                    row[kind + suffix + "_n"] = 20
                    row[kind + suffix + "_p95_ms"] = 100
            self.rows.append(row)

    def test_nearest_rank(self):
        self.assertEqual(percentile(list(range(20, 0, -1)), 0.95), 19)

    def test_missing_round(self):
        with self.assertRaises(AssertionError):
            compare(self.rows[:-1])

    def test_insufficient_overlap(self):
        self.rows[0]["orderOverlap_n"] = 19
        self.assertEqual(
            [r["metric"] for r in compare(self.rows) if r["gate"] == "INSUFFICIENT"],
            ["orderOverlap"],
        )

    def test_median_threshold(self):
        for row in self.rows:
            if row["group"][0] == "B":
                row["drain_s"] = 110
            if row["group"] in ("C2", "C3"):
                row["order_p95_ms"] = 111
        self.assertEqual(
            [r["metric"] for r in compare(self.rows) if r["gate"] != "PASS"], ["order"]
        )


if __name__ == "__main__":
    unittest.main()
