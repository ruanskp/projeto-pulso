import unittest

from diagnostics.__main__ import analyze


class DiagnosticsTest(unittest.TestCase):
    def setUp(self):
        self.report = {
            "schema_version": 1,
            "captured_at": "2026-01-01T12:00:00Z",
            "low_memory": True,
            "storage": {"total_bytes": 100, "available_bytes": 10},
            "battery_percent": 15,
            "battery_temperature_c": 45,
        }

    def test_thresholds(self):
        self.assertEqual(analyze(self.report)["findings"], {
            "ram": "ATTENTION", "storage": "NORMAL",
            "battery": "ATTENTION", "battery_temperature": "ATTENTION",
        })
        self.report["storage"]["available_bytes"] = 9
        self.assertEqual(analyze(self.report)["attention_count"], 4)

    def test_missing_metrics_are_unavailable(self):
        for key in ("low_memory", "storage", "battery_percent", "battery_temperature_c"):
            self.report[key] = None
        self.assertEqual(analyze(self.report)["unavailable_count"], 4)

    def test_invalid_level(self):
        for invalid in (True, -1, 101, float("nan")):
            with self.subTest(invalid=invalid), self.assertRaises(ValueError):
                analyze(dict(self.report, battery_percent=invalid))

    def test_invalid_capacity(self):
        with self.assertRaises(ValueError):
            analyze(dict(self.report, storage={"total_bytes": 1, "available_bytes": 2}))

    def test_unknown_schema(self):
        with self.assertRaises(ValueError):
            analyze(dict(self.report, schema_version=2))
