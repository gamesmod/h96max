"""D-pad navigation and dangerous-operation confirmations in apps/files (issue #54)."""
import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]
APP = (ROOT / "apps/files/src/org/tvbox/files/MainActivity.java").read_text(encoding="utf-8")


class FilesDpadTests(unittest.TestCase):
    def test_long_ok_opens_actions_short_ok_activates(self):
        self.assertIn("okDownAt = ev.getEventTime()", APP)
        self.assertIn("ev.getEventTime() - okDownAt >= 600", APP)
        self.assertIn("KEYCODE_DPAD_CENTER", APP)
        self.assertIn("KEYCODE_MENU", APP)
        self.assertIn("KEYCODE_BACK", APP)

    def test_no_dead_focus_stack_field(self):
        self.assertNotIn("focusStack", APP)

    def test_paste_confirms_overwrite_of_existing_destination(self):
        self.assertIn('Root.run("FS_STAT " + dest).ok', APP)
        self.assertIn("confirmOverwrite(src, move, dest)", APP)
        self.assertIn("Файл уже существует в папке назначения и будет заменён.", APP)
        self.assertIn('setPositiveButton("Заменить"', APP)

    def test_delete_keeps_explicit_root_confirmation(self):
        self.assertIn("Удаление выполняется с правами root", APP)
        self.assertIn('setPositiveButton("Удалить"', APP)
        self.assertIn('"FS_DELETE " + p', APP)

    def test_stays_dx_legacy_compatible(self):
        self.assertNotIn("->", APP)
        self.assertNotIn("::", APP)


if __name__ == "__main__":
    unittest.main()
