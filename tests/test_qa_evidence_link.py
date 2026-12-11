"""The 0.4.14 dev evidence file must point at a real commit and stay not_verified (issues #61/#50)."""
import json
import pathlib
import re
import subprocess
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]
EVIDENCE = ROOT / "docs/release-qa/0.4.14-dev.json"


class QaEvidenceLinkTests(unittest.TestCase):
    def setUp(self):
        self.data = json.loads(EVIDENCE.read_text(encoding="utf-8"))

    def test_dev_channel_and_hardware_not_verified(self):
        self.assertEqual("0.4.14", self.data["version"])
        self.assertEqual("dev", self.data["channel"])
        self.assertEqual("not_verified", self.data["hardware_acceptance"])

    def test_candidate_fields_are_well_formed(self):
        c = self.data["candidate"]
        self.assertIsInstance(c["actions_run_id"], int)
        self.assertRegex(c["source_commit"], r"^[0-9a-f]{40}$")
        self.assertRegex(c["ota_sha256"], r"^[0-9a-f]{64}$")

    def test_source_commit_exists_in_git(self):
        sha = self.data["candidate"]["source_commit"]
        shallow = subprocess.run(["git", "rev-parse", "--is-shallow-repository"],
                                 cwd=ROOT, capture_output=True, text=True).stdout.strip()
        if shallow == "true":
            self.skipTest("shallow checkout: commit object not present locally")
        proc = subprocess.run(["git", "cat-file", "-e", sha + "^{commit}"],
                              cwd=ROOT, capture_output=True)
        self.assertEqual(0, proc.returncode, sha)


if __name__ == "__main__":
    unittest.main()
