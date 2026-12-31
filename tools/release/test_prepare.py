import os
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest.mock import patch

from prepare import ABOUT, GRADLE, LOG, RECORDS, active, apply, plan, store_path
from test_record import PATH, HEADER, FIX


class Preparation(unittest.TestCase):
    def setUp(self):
        root = Path.cwd()
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        os.chdir(tmp.name)
        self.addCleanup(os.chdir, root)
        for file in (ABOUT, GRADLE, LOG, store_path(5)):
            file.parent.mkdir(parents=True, exist_ok=True)
        GRADLE.write_text('versionCode = if (upgradeBaseline) 1 else 5\n'
                          'versionName = if (upgradeBaseline) "1.0.0-rc1" else "1.0.0"\n')
        ABOUT.write_text('<string name="release_codename" translatable="false">Aspen</string>')
        LOG.write_text("# Changelog\n\n## Texto Aspen 1.0.0 (build 5) — 30 December 2026\n\nPast.\n")
        store_path(5).write_text("Past.")
        subprocess.run(["git", "init", "-q"], check=True)
        self.commit()
        RECORDS.mkdir(parents=True)
        Path(PATH).write_text(HEADER + FIX)

    def commit(self):
        subprocess.run(["git", "add", "."], check=True)
        subprocess.run(["git", "-c", "user.name=Fixture", "-c", "user.email=test@example.org",
                        "-c", "commit.gpgsign=false", "commit", "-qm", "fixture"], check=True)

    def test_refresh(self):
        original = LOG.read_bytes()
        for text in (FIX, "Added tabs.", "## Fixes\n- Fixed a bug."):
            Path(PATH).write_text(HEADER + text)
            work = plan(PATH)
            self.assertTrue(work[1])
            apply(*work)
            self.assertEqual(plan(PATH)[1], {})
            active("1.0.1", "6", "Aspen")
            self.assertTrue(LOG.read_bytes().endswith(original.split(b"\n\n", 1)[1]))
            self.assertIn('if (upgradeBaseline) "1.0.0-rc1"', GRADLE.read_text())
        self.commit()
        second = "docs/releases/v1.1.0.md"
        Path(second).write_text(HEADER.replace("1.0.1", "1.1.0").replace("6", "7")
                                .replace("Aspen", "Elm") + FIX)
        apply(*plan(second))
        active("1.1.0", "7", "Elm")
        self.assertIn("Elm", ABOUT.read_text())

    def test_conflict(self):
        apply(*plan(PATH))
        store_path(6).write_text("Manual edit")
        with self.assertRaisesRegex(ValueError, "Conflicting"):
            plan(PATH)
        with self.assertRaisesRegex(ValueError, "Stale"):
            active("1.0.1", "6", "Aspen")
        Path(PATH).unlink()
        with self.assertRaisesRegex(ValueError, "Missing"):
            active("1.0.1", "6", "Aspen")

    def test_rollback(self):
        replace = os.replace

        def fail(src, dst):
            if dst == store_path(6):
                raise OSError("test interruption")
            replace(src, dst)

        work = plan(PATH)
        with patch("os.replace", fail), self.assertRaises(OSError):
            apply(*work)
        self.assertEqual(plan(PATH), work)
        self.assertFalse(store_path(6).exists())

    def test_read_only_check(self):
        helper = Path(__file__).resolve().with_name("manage.py")
        command = ["python3", str(helper), "check", PATH]
        original = plan(PATH)
        result = subprocess.run(command, text=True, capture_output=True)
        self.assertNotEqual(result.returncode, 0)
        for path in original[1]:
            self.assertIn(str(path), result.stderr)
        self.assertEqual(original, plan(PATH))
        self.assertFalse(original[2].exists())
        apply(*original)
        subprocess.run(command, check=True, capture_output=True)

    def test_committed_refresh_and_freeze(self):
        apply(*plan(PATH))
        self.commit()
        plan(PATH)[2].unlink()
        Path(PATH).write_text(HEADER + "Fixed opening files.")
        apply(*plan(PATH))
        self.commit()
        subprocess.run(["git", "-c", "tag.gpgSign=false", "tag", "v1.0.1"], check=True)
        active("1.0.1", "6", "Aspen")
        with self.assertRaisesRegex(ValueError, "published"):
            plan(PATH)
        Path(PATH).unlink()
        with self.assertRaisesRegex(ValueError, "Published record"):
            active("1.0.0", "5", "Aspen")

    def test_reject_progression(self):
        for old, new in [("build: 6", "build: 5"), ("build: 6", "build: 2"), ("Aspen", "Oak")]:
            Path(PATH).write_text(HEADER.replace(old, new) + FIX)
            with self.assertRaises(ValueError):
                plan(PATH)
        Path(PATH).unlink()
        second = "docs/releases/v1.10.0.md"
        Path(second).write_text(HEADER.replace("1.0.1", "1.10.0") + FIX)
        with self.assertRaisesRegex(ValueError, "already used"):
            plan(second)

    def test_simultaneous_edit(self):
        work = plan(PATH)
        original = GRADLE.read_bytes()
        LOG.write_text("Another edit.")
        with self.assertRaisesRegex(ValueError, "Concurrent edit"):
            apply(*work)
        self.assertEqual(LOG.read_text(), "Another edit.")
        self.assertEqual(GRADLE.read_bytes(), original)

    def test_signed_candidates_with_one_pin(self):
        from manifest import candidate, create, git, serialize, verified_tag
        from release_gate import prior_history, trust
        with tempfile.TemporaryDirectory() as home, patch.dict(os.environ, {
            "GNUPGHOME": home, "GIT_CONFIG_GLOBAL": os.devnull, "GIT_CONFIG_NOSYSTEM": "1"
        }, clear=False):
            try:
                subprocess.run(["gpg", "--batch", "--pinentry-mode", "loopback", "--passphrase", "",
                                "--quick-generate-key", "Release <test@example.invalid>",
                                "ed25519", "sign", "1d"], check=True)
                keys = subprocess.check_output(["gpg", "--with-colons", "--list-keys"], text=True)
                fp = next(line.split(":")[9] for line in keys.splitlines() if line.startswith("fpr:"))
                public = subprocess.check_output(["gpg", "--armor", "--export", fp])
                git("config", "user.name", "Test")
                git("config", "user.email", "test@example.invalid")
                git("commit", "-q", "--allow-empty", "-S" + fp, "-m", "Approved tools")
                pin = git("rev-parse", "HEAD")
                os.environ.update(RELEASE_TOOLS_SHA=pin, RELEASE_PUBLIC_KEY=public.decode(),
                                  RELEASE_SIGNER_FINGERPRINT=fp)
                with self.assertRaisesRegex(ValueError, "Dirty"):
                    trust("a"*40)
                with self.assertRaisesRegex(ValueError, "Wrong tools"):
                    trust(pin)
                for version, tree, code in [("1.0.1", "Aspen", "6"), ("1.1.0", "Elm", "7")]:
                    tag = "v" + version
                    path = RECORDS / (tag + ".md")
                    path.write_text(HEADER.replace("1.0.1", version).replace("Aspen", tree)
                                    .replace("build: 6", "build: " + code) + FIX)
                    apply(*plan(path))
                    self.commit()
                    rev = git("rev-parse", "HEAD")
                    item, _ = candidate(rev, tag)
                    data = create(item, rev, pin, "1/1", "2/1", "3/1", "c"*64)
                    git("tag", "-s", "-u", fp, tag, "-m", serialize(data))
                    self.assertEqual(verified_tag(tag, rev, public, fp, pin)[0], data)
                    for signer, target, tools in [("0"*40, rev, pin), (fp, pin, pin), (fp, rev, "a"*40)]:
                        with self.assertRaises(ValueError):
                            verified_tag(tag, target, public, signer, tools)
                # Only the synthetic tags exist in this disposable repository.
                _, prior = candidate(rev, tag)
                with patch("release_gate.HISTORY", {}):
                    prior_history(rev, prior, public, fp)
                    old = "v1.0.1"
                    first = git("rev-parse", old + "^{commit}")
                    git("update-ref", "refs/tags/" + old, git("rev-parse", tag))
                    with self.assertRaisesRegex(ValueError, "Unexpected tag header"):
                        prior_history(rev, prior, public, fp)
                    git("tag", "-f", "-s", "-u", fp, old, first, "-m", serialize(data))
                    with self.assertRaisesRegex(ValueError, "Manifest mismatch"):
                        prior_history(rev, prior, public, fp)
                git("checkout", "-q", "--detach", pin)
                self.assertEqual(trust(rev)[0], pin)
            finally:
                subprocess.run(["gpgconf", "--kill", "gpg-agent"], check=True)
