import importlib.util
import os
import pathlib
import unittest
import urllib.error
from unittest import mock


ROOT = pathlib.Path(__file__).resolve().parents[1]
SPEC = importlib.util.spec_from_file_location(
    "mistral_delegate", ROOT / "tools" / "mistral_delegate.py"
)
MODULE = importlib.util.module_from_spec(SPEC)
assert SPEC.loader is not None
SPEC.loader.exec_module(MODULE)


class MistralDelegateTests(unittest.TestCase):
    def test_auto_routes_routine_task_to_small(self):
        complexity = MODULE.choose_complexity("Сделай краткое резюме текста.", "auto")
        self.assertEqual(complexity, "routine")
        self.assertEqual(MODULE.choose_model(complexity), "mistral-small-latest")

    def test_auto_routes_high_impact_task_to_large(self):
        complexity = MODULE.choose_complexity(
            "Проведи независимую проверку архитектуры безопасности.", "auto"
        )
        self.assertEqual(complexity, "complex")
        self.assertEqual(MODULE.choose_model(complexity), "mistral-large")

    def test_explicit_complexity_and_model_override_win(self):
        self.assertEqual(MODULE.choose_complexity("обычный текст", "complex"), "complex")
        self.assertEqual(MODULE.choose_model("complex", "custom-model"), "custom-model")

    def test_environment_model_overrides(self):
        with mock.patch.dict(
            os.environ,
            {"MISTRAL_ROUTINE_MODEL": "routine-v1", "MISTRAL_COMPLEX_MODEL": "complex-v1"},
        ):
            self.assertEqual(MODULE.choose_model("routine"), "routine-v1")
            self.assertEqual(MODULE.choose_model("complex"), "complex-v1")

    def test_secret_filter_blocks_common_credentials(self):
        blocked = (
            "-----BEGIN PRIVATE KEY-----",
            "Authorization: Bearer abcdefghijklmnopqrstuvwxyz",
            "api_key=abcdefghijklmnopqrstuvwxyz",
            "password: very-secret-password",
            "ghp_abcdefghijklmnopqrstuvwxyz123456",
            "mstrl_abcdefghijklmnopqrstuvwxyz123456",
            "glpat-abcdefghijklmnopqrstuvwxyz123456",
            "xox" + "b-1234567890-abcdefghijklmnopqrstuvwxyz",
            "AIzaabcdefghijklmnopqrstuvwxyz123456",
        )
        for value in blocked:
            with self.subTest(value=value):
                self.assertTrue(MODULE.contains_obvious_secret(value))

    def test_secret_filter_allows_variable_name_without_value(self):
        self.assertFalse(MODULE.contains_obvious_secret("Используй MISTRAL_API_KEY из env"))

    def test_extracts_string_and_chunked_content(self):
        self.assertEqual(
            MODULE.extract_text({"choices": [{"message": {"content": " result "}}]}),
            "result",
        )
        self.assertEqual(
            MODULE.extract_text(
                {"choices": [{"message": {"content": [{"text": "a"}, {"text": "b"}]}}]}
            ),
            "ab",
        )

    def test_api_key_is_required(self):
        with mock.patch.dict(os.environ, {}, clear=True):
            with self.assertRaisesRegex(MODULE.DelegationError, "MISTRAL_API_KEY"):
                MODULE.api_key()

    def test_http_error_does_not_expose_response_body_or_key(self):
        error = urllib.error.HTTPError(
            MODULE.API_URL, 401, "Unauthorized secret-body", {}, None
        )
        with mock.patch.object(MODULE.urllib.request, "urlopen", side_effect=error):
            with self.assertRaisesRegex(MODULE.DelegationError, r"HTTP 401") as raised:
                MODULE.request_json(MODULE.API_URL, "mstrl_not-a-real-key", {})
        self.assertNotIn("secret-body", str(raised.exception))
        self.assertNotIn("not-a-real-key", str(raised.exception))

    def test_request_uses_fixed_official_endpoint_and_bearer_header(self):
        response = mock.MagicMock()
        response.__enter__.return_value = response
        response.__exit__.return_value = False
        with mock.patch.object(MODULE.urllib.request, "urlopen", return_value=response):
            with mock.patch.object(MODULE.json, "load", return_value={"ok": True}):
                result = MODULE.request_json(MODULE.API_URL, "test-key", {"x": 1})
                request = MODULE.urllib.request.urlopen.call_args.args[0]
        self.assertEqual(result, {"ok": True})
        self.assertEqual(request.full_url, "https://api.mistral.ai/v1/chat/completions")
        self.assertEqual(request.get_header("Authorization"), "Bearer test-key")


if __name__ == "__main__":
    unittest.main()
