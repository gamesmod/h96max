"""Structured diagnostics events (issue #55): tvboxd Events log, EVENT command, feedback inclusion."""
import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]
EVENTS = (ROOT / "apps/tvboxd/src/org/tvbox/daemon/Events.java").read_text(encoding="utf-8")
MAIN = (ROOT / "apps/tvboxd/src/org/tvbox/daemon/Main.java").read_text(encoding="utf-8")
FIRSTBOOT = (ROOT / "overlay/vendor/bin/tvbox-firstboot.sh").read_text(encoding="utf-8")
CLEAN = (ROOT / "apps/clean/src/org/tvbox/clean/MainActivity.java").read_text(encoding="utf-8")
REPORT = (ROOT / "apps/clean/src/org/tvbox/clean/FeedbackReport.java").read_text(encoding="utf-8")
IPTV = (ROOT / "apps/iptv/src/org/tvbox/iptv/MainActivity.java").read_text(encoding="utf-8")


class DiagnosticsEventsTests(unittest.TestCase):
    def test_event_log_is_bounded_jsonl_with_rotation(self):
        self.assertIn("events.jsonl", EVENTS)
        self.assertIn("MAX_BYTES = 256L * 1024", EVENTS)
        self.assertIn("KEEP_SECONDS = 7L * 24 * 60 * 60", EVENTS)
        self.assertIn("prune(epoch)", EVENTS)
        self.assertIn("events.jsonl.tmp", EVENTS)
        self.assertIn("private static final Pattern LINE", EVENTS)
        self.assertIn("[0-9]{1,12}", EVENTS)

    def test_sanitizer_rejects_urls_tokens_and_long_values(self):
        self.assertIn('v.contains("://")', EVENTS)
        self.assertIn('v.length() > MAX_VALUE', EVENTS)
        self.assertIn("[0-9a-fA-F]{32,}", EVENTS)
        self.assertIn("[A-Za-z0-9+/_=-]{32,}", EVENTS)
        for token in ("URLConnection", "Socket", "https://", "http://"):
            self.assertNotIn(token, EVENTS)

    def test_event_command_gate_allows_only_known_apps(self):
        self.assertIn('IPTV = "org.tvbox.iptv"', MAIN)
        self.assertIn('TUBE = "org.tvbox.panadoniktube"', MAIN)
        self.assertIn("!iptv && !tube", MAIN)
        self.assertIn('(iptv || tube || pf) && cmd.startsWith("EVENT ")', MAIN)
        self.assertIn('cmd.equals("EVENT_HISTORY")', MAIN)
        self.assertIn('Events.handle(cmd.substring(6).trim())', MAIN)
        self.assertIn("Events.read(op)", MAIN)

    def test_boot_event_and_spool_drain_at_startup(self):
        self.assertIn("Events.drainSpool();", MAIN)
        self.assertIn('Events.record("daemon_start", "tvboxd"', MAIN)
        self.assertIn("printf 'boot_complete firstboot stage=done\\n'", FIRSTBOOT)
        self.assertIn("/data/vendor/tvbox/events-in", FIRSTBOOT)
        self.assertIn("drainSpool()", EVENTS)

    def test_feedback_report_includes_bounded_events_without_network(self):
        self.assertIn('writeEntry(zip, "events.jsonl", events)', REPORT)
        self.assertIn("MAX_EVENTS = 80", REPORT)
        self.assertIn("--- events.jsonl ---", REPORT)
        self.assertIn("FeedbackReport.create(startup, historyRows(), events)", CLEAN)
        self.assertIn('call("EVENT_HISTORY").get("EVENT")', CLEAN)
        for token in ("URLConnection", "Socket", "https://", "ACTION_SEND"):
            self.assertNotIn(token, REPORT)

    def test_iptv_emits_attempt_and_result_events(self):
        self.assertIn('tvboxdEvent("iptv_attempt"', IPTV)
        self.assertIn('tvboxdEvent("iptv_result"', IPTV)
        self.assertIn('"EVENT " + type + " iptv " + detail', IPTV)
        self.assertIn('LocalSocketAddress("tvboxd")', IPTV)
        self.assertNotIn("->", IPTV)

    def test_modified_apps_stay_dx_legacy_compatible(self):
        self.assertNotIn("->", CLEAN)
        self.assertNotIn("::", CLEAN)


if __name__ == "__main__":
    unittest.main()
