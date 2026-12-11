"""Deterministic voice-command parser prototype (issue #58): safe structured actions only."""
import importlib.util
import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]
SPEC = importlib.util.spec_from_file_location(
    "command_parser", ROOT / "apps/panadonik-voice/prototype/command_parser.py")
PARSER = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(PARSER)


class VoiceCommandParserTests(unittest.TestCase):
    def test_normalize_handles_yo_and_punctuation(self):
        self.assertEqual("привет мир", PARSER.normalize("  Привёт, мир! "))
        self.assertEqual("", PARSER.normalize(""))
        self.assertEqual("", PARSER.normalize(None))

    def test_volume_commands(self):
        self.assertEqual({"action": "volume", "level": 70}, PARSER.parse("Громкость семьдесят"))
        self.assertEqual({"action": "volume", "level": 5}, PARSER.parse("уровень звука 5"))
        self.assertEqual({"action": "volume_up"}, PARSER.parse("громче"))
        self.assertEqual({"action": "volume_down"}, PARSER.parse("тише"))
        self.assertEqual({"action": "mute"}, PARSER.parse("выключи звук"))
        self.assertEqual({"action": "unmute"}, PARSER.parse("включи звук"))
        self.assertEqual({"action": "unknown"}, PARSER.parse("громкость двести"))

    def test_playback_commands(self):
        self.assertEqual({"action": "pause"}, PARSER.parse("пауза"))
        self.assertEqual({"action": "play"}, PARSER.parse("продолжи воспроизведение"))
        self.assertEqual({"action": "stop"}, PARSER.parse("стоп"))

    def test_channel_switch_and_request(self):
        self.assertEqual({"action": "next_channel"}, PARSER.parse("следующий канал"))
        self.assertEqual({"action": "prev_channel"}, PARSER.parse("канал назад"))
        r = PARSER.parse("Включи канал Россия 1")
        self.assertEqual("play_channel", r["action"])
        self.assertEqual("россия 1", r["query"])

    def test_app_launch_uses_allowlist_only(self):
        r = PARSER.parse("Открой ютуб")
        self.assertEqual({"action": "launch_app", "package": "org.tvbox.panadoniktube"}, r)
        self.assertEqual({"action": "launch_app", "package": "com.android.tv.settings"}, PARSER.parse("открой настройки"))
        r = PARSER.parse("открой что-нибудь")
        self.assertEqual("search", r["action"])
        self.assertNotIn("package", r)

    def test_unknown_never_executes(self):
        for text in ("", "   ", "съешь же ещё этих мягких французских булок", "rm -rf /"):
            self.assertEqual({"action": "unknown"}, PARSER.parse(text))

    def test_no_shell_or_network_surface(self):
        src = pathlib.Path(PARSER.__file__).read_text(encoding="utf-8")
        for token in ("subprocess", "os.system", "socket", "urllib", "requests", "eval(", "exec("):
            self.assertNotIn(token, src)


if __name__ == "__main__":
    unittest.main()
