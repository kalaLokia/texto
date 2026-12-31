import unittest

from record import parse

PATH = "docs/releases/v1.0.1.md"
HEADER = """---
format: 1
version: 1.0.1
build: 6
codename: Aspen
channel: stable
date: 2030-01-15
---

"""
FIX = "Fixed reopening a file."


class Records(unittest.TestCase):
    def test_single(self):
        release = parse(PATH, HEADER + FIX)
        self.assertEqual(release, parse(PATH, HEADER + FIX))
        self.assertEqual(release.store, FIX + "\n")
        self.assertIn("15 January 2030", release.changelog)
        self.assertIn("Source (pending)", release.preview())
        self.assertEqual(release.preview("a"*40, 42).count("Certificate SHA-256"), 1)

    def test_overrides(self):
        record = HEADER + """## Fixes
- Fixed reopening files.
## Changes
- Added tabs.
## Before updating
Back up files.
## GitHub override
### Files
- Fixed opening.
### Editor
- Added a tab.
## Fastlane override
Updated store.
## Changelog override
Updated history.
## Known issues
**Large files** may be slow."""
        release = parse(PATH, record)
        for value, unique in zip((release.body, release.store, release.changelog),
                                 ("## Editor", "Updated store.", "Updated history.")):
            self.assertIn(unique, value)
            self.assertEqual(value.count("Back up files."), 1)
            self.assertEqual(value.count("may be slow."), 1)
        self.assertNotIn("**", release.store)
        self.assertIn("### Changes", parse(PATH, record.split("## GitHub")[0]).changelog)

    def test_limit(self):
        self.assertEqual(len(parse(PATH, HEADER + "🌲"*499).store), 500)
        with self.assertRaises(ValueError):
            parse(PATH, HEADER + "🌲"*500)

    def test_invalid(self):
        for bad in ("# Title", "Texto Aspen 1.0.1", "TODO", "## Changes\nNo bullets",
                    "### Nested\n- Fixed", "## Fixes", "## A\n- A\n## A\n- B",
                    FIX + "\n## GitHub override\nShort\n## GitHub override\nOther",
                    FIX + "\n## GitHub override\n### Known issues\n- A"):
            with self.subTest(bad=bad), self.assertRaises(ValueError):
                parse(PATH, HEADER + bad)
        for before, after in (("stable", "beta"), ("build: 6\n", ""), ("6", "06"),
                              ("2030-01", "2030-13"), ("format: 1", "format: 2"),
                              ("Aspen", "Aspen\nbuild: 7"), ("channel", "other")):
            with self.assertRaises(ValueError):
                parse(PATH, HEADER.replace(before, after) + FIX)
        with self.assertRaises(ValueError):
            parse("../" + PATH, HEADER + FIX)
