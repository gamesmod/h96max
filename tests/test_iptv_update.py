"""Runtime IPTV playlist update (issue #56): validation, atomic replace, rollback, offline."""
import importlib.util
import pathlib
import tempfile
import unittest
from unittest import mock

ROOT = pathlib.Path(__file__).resolve().parents[1]
SPEC = importlib.util.spec_from_file_location("iptv_update", ROOT / "tools/iptv-update.py")
UPDATE = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(UPDATE)

GOOD = "#EXTM3U\n#EXTINF:-1,Канал\nhttp://example.test/1\n"
BAD_CREDENTIALS = "#EXTM3U\n#EXTINF:-1,Канал\nhttp://user:pass@example.test/1\n"


class IptvUpdateTests(unittest.TestCase):
    def test_offline_update_keeps_target_and_reports(self):
        with tempfile.TemporaryDirectory() as d:
            target = pathlib.Path(d) / "iptv.m3u"
            target.write_text(GOOD, encoding="utf-8")
            ok, message, version = UPDATE.update(target, online=False)
            self.assertFalse(ok)
            self.assertEqual("offline", message)
            self.assertIsNone(version)
            self.assertEqual(GOOD, target.read_text(encoding="utf-8"))
            self.assertEqual([], list(pathlib.Path(d).glob("*.bak")))

    def test_atomic_replace_swaps_content_and_keeps_backup(self):
        with tempfile.TemporaryDirectory() as d:
            target = pathlib.Path(d) / "iptv.m3u"
            candidate = pathlib.Path(d) / "candidate.m3u"
            target.write_text(GOOD, encoding="utf-8")
            candidate.write_text(BAD_CREDENTIALS, encoding="utf-8")
            backup = UPDATE.atomic_replace(target, candidate)
            self.assertEqual(BAD_CREDENTIALS, target.read_text(encoding="utf-8"))
            self.assertEqual(GOOD, pathlib.Path(backup).read_text(encoding="utf-8"))
            self.assertEqual([], list(pathlib.Path(d).glob("*.new")))

    def test_failed_replace_rolls_back_to_previous_content(self):
        with tempfile.TemporaryDirectory() as d:
            target = pathlib.Path(d) / "iptv.m3u"
            candidate = pathlib.Path(d) / "candidate.m3u"
            target.write_text(GOOD, encoding="utf-8")
            candidate.write_text(BAD_CREDENTIALS, encoding="utf-8")
            real_replace = UPDATE.os.replace
            calls = {"n": 0}

            def failing_replace(src, dst, *a, **kw):
                calls["n"] += 1
                if str(dst).endswith(".new") is False and str(dst) == str(target):
                    raise OSError("simulated write failure")
                return real_replace(src, dst, *a, **kw)

            with mock.patch.object(UPDATE.os, "replace", side_effect=failing_replace):
                with self.assertRaises(OSError):
                    UPDATE.atomic_replace(target, candidate)
            self.assertEqual(GOOD, target.read_text(encoding="utf-8"))
            self.assertEqual([], list(pathlib.Path(d).glob("*.new")))

    def test_validate_rejects_playlist_with_credentials(self):
        with tempfile.TemporaryDirectory() as d:
            bad = pathlib.Path(d) / "bad.m3u"
            bad.write_text(BAD_CREDENTIALS, encoding="utf-8")
            ok, detail = UPDATE.validate(bad, min_adult=1)
            self.assertFalse(ok)
            self.assertIn("учётными данными", detail)

    def test_update_rolls_back_when_validation_fails(self):
        with tempfile.TemporaryDirectory() as d:
            target = pathlib.Path(d) / "iptv.m3u"
            target.write_text(GOOD, encoding="utf-8")
            with mock.patch.object(UPDATE, "build_candidate") as build, \
                 mock.patch.object(UPDATE, "validate", return_value=(False, "каналов 18+ 0")):
                def write_candidate(out, sources):
                    pathlib.Path(out).write_text(BAD_CREDENTIALS, encoding="utf-8")
                build.side_effect = write_candidate
                ok, message, version = UPDATE.update(target, online=True)
            self.assertFalse(ok)
            self.assertTrue(message.startswith("validate:"))
            self.assertIsNone(version)
            self.assertEqual(GOOD, target.read_text(encoding="utf-8"))
            self.assertEqual([], list(pathlib.Path(d).glob("*.bak")))

    def test_update_applies_valid_candidate_atomically(self):
        with tempfile.TemporaryDirectory() as d:
            target = pathlib.Path(d) / "iptv.m3u"
            target.write_text(GOOD, encoding="utf-8")
            with mock.patch.object(UPDATE, "build_candidate") as build, \
                 mock.patch.object(UPDATE, "validate", return_value=(True, "")):
                def write_candidate(out, sources):
                    pathlib.Path(out).write_text(BAD_CREDENTIALS, encoding="utf-8")
                build.side_effect = write_candidate
                ok, message, version = UPDATE.update(target, online=True)
            self.assertTrue(ok)
            self.assertEqual("ok", message)
            self.assertRegex(version, r"^\d{8}T\d{6}Z$")
            self.assertEqual(BAD_CREDENTIALS, target.read_text(encoding="utf-8"))
            self.assertEqual(1, len(list(pathlib.Path(d).glob("*.bak"))))


if __name__ == "__main__":
    unittest.main()
