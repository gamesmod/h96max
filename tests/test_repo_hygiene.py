import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parent.parent


class RepoHygieneTests(unittest.TestCase):
    def test_no_temporary_tmp_scripts_in_tools(self):
        leftovers = sorted(p.name for p in (ROOT / "tools").glob("_tmp_*"))
        self.assertEqual([], leftovers)


if __name__ == "__main__":
    unittest.main()
