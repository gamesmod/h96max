"""In-app channel queue: PAGE/CH ± switch with wraparound over the active list (issue #51)."""
import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]
APP = (ROOT / "apps/iptv/src/org/tvbox/iptv/MainActivity.java").read_text(encoding="utf-8")


class IptvChannelSwitchTests(unittest.TestCase):
    def test_page_and_channel_keys_switch_active_list(self):
        self.assertIn("KEYCODE_PAGE_DOWN", APP)
        self.assertIn("KEYCODE_CHANNEL_DOWN", APP)
        self.assertIn("KEYCODE_PAGE_UP", APP)
        self.assertIn("KEYCODE_CHANNEL_UP", APP)
        self.assertIn("switchChannel(1)", APP)
        self.assertIn("switchChannel(-1)", APP)

    def test_switch_wraps_around_and_tracks_position(self):
        self.assertIn("List<String[]> activeList;", APP)
        self.assertIn("int activePos = -1;", APP)
        self.assertIn("activeList = chans;", APP)
        self.assertIn("activePos = pos;", APP)
        self.assertIn("((activePos + delta) % activeList.size() + activeList.size()) % activeList.size()", APP)

    def test_switch_is_logged_as_structured_event(self):
        self.assertIn('tvboxdEvent("iptv_channel_switch"', APP)

    def test_stays_dx_legacy_compatible(self):
        self.assertNotIn("->", APP)
        self.assertNotIn("::", APP)


if __name__ == "__main__":
    unittest.main()
