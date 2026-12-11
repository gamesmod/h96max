"""Guard the local-only feedback snapshot and preview/export wiring."""
import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]
APP = (ROOT / "apps/clean/src/org/tvbox/clean/MainActivity.java").read_text()
REPORT = (ROOT / "apps/clean/src/org/tvbox/clean/FeedbackReport.java").read_text()
PERF = (ROOT / "apps/tvboxd/src/org/tvbox/daemon/Perf.java").read_text()

class FeedbackExportTests(unittest.TestCase):
    def test_feedback_remains_compatible_with_legacy_dx(self):
        self.assertNotIn("->", APP)
        self.assertNotIn("::", APP)

    def test_preview_precedes_saf_and_exports_same_snapshot(self):
        preview = APP.split("void showFeedback()", 1)[1].split("void exportFeedback(", 1)[0]
        self.assertIn('setPositiveButton("Сохранить ZIP"', preview)
        self.assertIn("exportFeedback(report)", preview)
        self.assertIn("report.preview()", preview)
        self.assertIn('"perf-feedback-preview"', preview)
        self.assertIn("pendingFeedback = report;", APP)
        self.assertIn("report.writeZip(out)", APP)
        self.assertIn('"perf-feedback-export"', APP)
        self.assertNotIn("ACTION_SEND", preview)
        self.assertNotIn("ACTION_VIEW", preview)

    def test_bundle_contains_only_fixed_entries_and_bounded_numeric_csv(self):
        self.assertIn('writeEntry(zip, "report.txt", report)', REPORT)
        self.assertIn('writeEntry(zip, "performance.csv", csv)', REPORT)
        self.assertIn("MAX_SAMPLES = 120", REPORT)
        self.assertIn("ROW.matcher(row).matches()", REPORT)
        for token in ("logcat", "URLConnection", "Socket", "https://"):
            self.assertNotIn(token, REPORT)
        self.assertIn('line.matches("UPTIME [0-9]{1,9}")', PERF)
        self.assertIn("age > elapsed", PERF)
