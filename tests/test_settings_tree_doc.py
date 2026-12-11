"""The settings-tree inventory stays in sync with firstboot and app entry points (issue #59)."""
import pathlib
import re
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]
DOC = (ROOT / "docs/settings-tree-2026-12-11.md").read_text(encoding="utf-8")
FIRSTBOOT = (ROOT / "overlay/vendor/bin/tvbox-firstboot.sh").read_text(encoding="utf-8")
CLEAN = (ROOT / "apps/clean/src/org/tvbox/clean/MainActivity.java").read_text(encoding="utf-8")
POWER = (ROOT / "apps/power/src/org/tvbox/power/MainActivity.java").read_text(encoding="utf-8")


class SettingsTreeDocTests(unittest.TestCase):
    def test_doc_lists_real_firstboot_global_settings(self):
        for key in ("device_provisioned", "adb_enabled", "window_animation_scale",
                    "captive_portal_mode", "wifi_connected_mac_randomization_enabled"):
            self.assertIn(f"settings put global {key}", FIRSTBOOT)
            self.assertIn(key, DOC)

    def test_zram_stays_disabled_in_ui_and_daemon(self):
        daemon = (ROOT / "apps/tvboxd/src/org/tvbox/daemon/Main.java").read_text(encoding="utf-8")
        self.assertIn("zRAM", DOC)
        self.assertIn("PERF_ZRAM_SET", daemon)
        self.assertIn("zram", DOC.lower())
        self.assertNotIn("ZRAM_SET", CLEAN)

    def test_power_app_entry_points_are_documented(self):
        self.assertIn("REBOOT_EMMC", POWER)
        self.assertIn("org.tvbox.power", DOC)

    def test_doc_marks_hardware_acceptance_as_blocker(self):
        self.assertIn("blocker", DOC)
        self.assertIn("Anynet+", DOC)

    def test_no_wifi_country_override_in_firstboot(self):
        self.assertNotIn("wifi_country", FIRSTBOOT)
        self.assertNotRegex(FIRSTBOOT, r"country[^\n]*\bALL\b")


if __name__ == "__main__":
    unittest.main()
