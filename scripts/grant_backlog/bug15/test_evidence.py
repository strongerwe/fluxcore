import unittest
from evidence import peak, stats, products
from pathlib import Path
from tempfile import TemporaryDirectory


class EvidenceTests(unittest.TestCase):
    def test_overlap(self):
        jobs = [(0, 0, 10, "ok"), (5, 5, 11, "ok"), (10, 10, 12, "ok")]
        self.assertEqual(peak(jobs), 2)
        self.assertEqual(
            peak([(0, 0, 7, "ok"), (5, 5, None, "skipped"), (10, 10, 17, "ok")]), 1
        )

    def test_no_success(self):
        self.assertEqual(stats("C1", "order", [])["p95_ms"], "")
        self.assertEqual(stats("C1", "order", range(1, 21))["p95_ms"], 19)

    def test_separate_visits(self):
        with TemporaryDirectory() as path:
            d = Path(path)
            (
                d / "product.log"
            ).write_text("""2026-12-29T10:00:00.000+08:00 [exec-1] method=GET traceId=abcd
diag product thread=http-exec-1 headerUs=2000 variantsUs=500
2026-12-29T10:00:00.003+08:00 [exec-1] traceId=abcd result=200 code=OK
2026-12-29T10:00:00.007+08:00 [exec-1] method=GET traceId=abcd
2026-12-29T10:00:00.570+08:00 [exec-1] traceId=abcd result=200 code=OK
""")
            a, b = products(d, 0)
            self.assertEqual(
                (
                    a["visit"],
                    a["header_ms"],
                    b["visit"],
                    b["elapsed_ms"],
                    b["header_ms"],
                ),
                (1, 2, 2, 563, ""),
            )
            self.assertNotIn("abcd", str(a))


if __name__ == "__main__":
    unittest.main()
