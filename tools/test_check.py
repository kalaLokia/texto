import re
import sys
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

import check


class Checks(unittest.TestCase):
    def test_paths(self):
        for path, jobs in [
            ("README.md", set()), ("app/res/icon.png", {"android"}),
            ("core-rs/Cargo.lock", {"android", "rust"}),
            ("app/core/NativeLib.kt", {"android", "rust"}),
            ("tools/release/test.py", {"release"}),
            ("docs/releases/v1.0.1.md", {"release"}),
            ("tools/check.py", check.ALL), ("unknown", check.ALL)
        ]:
            self.assertEqual(check.select([path]), jobs)
        self.assertEqual(check.select(["app/a", "tools/release/a"]), {"android", "release"})
        self.assertEqual(check.changed("missing-base-for-test-0000"), check.ALL)
        self.assertEqual(check.changed(""), check.ALL)

    def test_body(self):
        check.notes("Fixed a crash when opening an empty file.")
        check.notes("## Changes\nAdded a shortcut.")
        for bad in ("# Title\nText", "##  \nText", "## Changes\n\n## More\nText",
                    "## End", "Fixed <symptom>", "{{prompt}}", "TODO", ""):
            with self.assertRaises(ValueError, msg=bad):
                check.notes(bad)

    def test_limit(self):
        text = "🌳" * 498 + "\nA"
        check.fastlane(text)
        with self.assertRaises(ValueError):
            check.fastlane(text + "\n")

    def test_anchor(self):
        with tempfile.TemporaryDirectory() as folder:
            page = Path(folder) / "test.md"
            page.write_text('## Here\n<a href="#gone">link</a>')
            with self.assertRaises(ValueError):
                check.links(page)

    def test_legacy_links(self):
        self.assertIn("install-or-update-a-github-apk",
                      check.anchors(Path("docs/releasing.md").read_text()))
        self.assertIn("phase-9-offline-reader",
                      check.anchors(Path("docs/verification.md").read_text()))

    def test_code(self):
        original = Path.read_text

        def mismatched_code(path):
            text = original(path)
            if path == Path("CHANGELOG.md"):
                return re.sub(r"\(build (\d+)\)", lambda m: f"(build {int(m[1]) + 1})",
                              text, count=1)
            return text

        with patch.object(Path, "read_text", mismatched_code):
            with self.assertRaisesRegex(ValueError, "Production metadata differs"):
                check.metadata()

    def test_empty_filter(self):
        with patch("builtins.print"), self.assertRaises(ValueError):
            check.isolated([sys.executable, "-c", "print('test result: ok. 0 passed;')"])


if __name__ == "__main__":
    unittest.main()
