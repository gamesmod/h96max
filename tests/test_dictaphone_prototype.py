"""Dictaphone prototype state machine (issue #57): visible start/stop, local save, refusals."""
import importlib.util
import pathlib
import tempfile
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]
SPEC = importlib.util.spec_from_file_location(
    "recorder", ROOT / "apps/panadonik-voice/prototype/dictaphone/recorder.py")
REC = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(REC)


class DictaphonePrototypeTests(unittest.TestCase):
    def test_visible_start_stop_saves_locally(self):
        with tempfile.TemporaryDirectory() as d:
            r = REC.Dictaphone(d)
            name = r.start()
            self.assertEqual("recording", r.state)
            self.assertTrue(name.startswith("rec-"))
            path = r.stop()
            self.assertEqual("idle", r.state)
            self.assertTrue(pathlib.Path(path).is_file())
            self.assertEqual([path], r.list_recordings())

    def test_refusals_do_not_record(self):
        with tempfile.TemporaryDirectory() as d:
            r = REC.Dictaphone(d)
            with self.assertRaisesRegex(REC.RecorderError, "permission_denied"):
                r.start(permission=False)
            with self.assertRaisesRegex(REC.RecorderError, "no_microphone"):
                r.start(has_mic=False)
            self.assertEqual("idle", r.state)
            self.assertEqual([], r.list_recordings())

    def test_double_start_and_stop_without_recording_fail(self):
        with tempfile.TemporaryDirectory() as d:
            r = REC.Dictaphone(d)
            r.start()
            with self.assertRaisesRegex(REC.RecorderError, "already_recording"):
                r.start()
            r.stop()
            with self.assertRaisesRegex(REC.RecorderError, "not_recording"):
                r.stop()

    def test_cancel_discards_and_playback_only_own_files(self):
        with tempfile.TemporaryDirectory() as d:
            r = REC.Dictaphone(d)
            r.start()
            self.assertIsNone(r.stop(save=False))
            self.assertEqual([], r.list_recordings())
            r.start()
            path = r.stop()
            self.assertEqual(path, r.play(pathlib.Path(path).name))
            with self.assertRaisesRegex(REC.RecorderError, "not_found"):
                r.play("../outside.pcm")

    def test_no_network_or_hidden_recording_surface(self):
        src = pathlib.Path(REC.__file__).read_text(encoding="utf-8")
        for token in ("socket", "urllib", "requests", "http", "subprocess"):
            self.assertNotIn(token, src)


if __name__ == "__main__":
    unittest.main()
