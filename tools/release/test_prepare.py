import os
from pathlib import Path
import runpy
import subprocess
import sys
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
        self.tag("v1.0.1")
        second = self.minor()
        apply(*plan(second))
        active("1.1.0", "7", "Elm")
        self.assertIn("Elm", ABOUT.read_text())
        self.commit()
        self.tag("v1.1.0")
        active("1.1.0", "7", "Elm")
        for checking in (False, True):
            with self.assertRaisesRegex(ValueError, "tagged"):
                plan(second, checking)

    def tag(self, name):
        subprocess.run(["git", "-c", "tag.gpgSign=false", "tag", name], check=True)

    def minor(self):
        second = "docs/releases/v1.1.0.md"
        Path(second).write_text(HEADER.replace("1.0.1", "1.1.0").replace("6", "7")
                                .replace("Aspen", "Elm") + FIX)
        return second

    def test_missing_prior_tag(self):
        apply(*plan(PATH))
        self.commit()
        second = self.minor()

        def snapshot():
            paths = [GRADLE, ABOUT, LOG, store_path(6), store_path(7), *Path(".git").glob("texto-*")]
            return {p: p.read_bytes() if p.exists() else None for p in paths}

        before = snapshot()
        for checking in (False, True):
            with self.assertRaisesRegex(ValueError, "Missing tag for v1.0.1"):
                plan(second, checking)
        with self.assertRaisesRegex(ValueError, "Missing tag for v1.0.1"):
            active("1.1.0", "7", "Elm")
        self.assertEqual(before, snapshot())

    def test_missing_middle_tag(self):
        apply(*plan(PATH))
        self.commit()
        self.tag("v1.0.1")
        apply(*plan(self.minor()))
        self.commit()
        third = RECORDS / "v1.1.1.md"
        third.write_text(HEADER.replace("1.0.1", "1.1.1").replace("build: 6", "build: 8")
                         .replace("Aspen", "Elm") + FIX)
        with self.assertRaisesRegex(ValueError, "Missing tag for v1.1.0"):
            plan(third)
        self.assertFalse(store_path(8).exists())

    def test_artifact_checkouts(self):
        apply(*plan(PATH))
        self.commit()
        self.tag("v1.0.1")
        second = self.minor()
        apply(*plan(second))
        self.commit()
        root = Path.cwd()
        script = Path(__file__).resolve().parents[1] / "sign-apks.py"
        run = subprocess.run

        def git_only(command, **kwargs):
            self.assertEqual(command[0], "git")
            return run(command, **kwargs)

        for name, flags, reason in [("full", [], "Missing tag"), ("shallow", ["--depth=1"], "Complete")]:
            subprocess.run(["git", "clone", "-q", "--no-tags", *flags, root.as_uri(), name], check=True)
            os.chdir(name)
            try:
                active("1.1.0", "7", "Elm", artifact_only=True)
                for check in (False, True):
                    with self.assertRaisesRegex(ValueError, reason):
                        plan(second, check)
                with self.assertRaisesRegex(ValueError, reason):
                    active("1.1.0", "7", "Elm")
                with patch.object(sys, "argv", [str(script), "--sign"]), patch("os.umask"), \
                        patch.dict(sys.modules, {"release.prepare": sys.modules["prepare"]}), \
                        patch("subprocess.run", side_effect=git_only):
                    with self.assertRaisesRegex(ValueError, reason):
                        runpy.run_path(str(script), run_name="__main__")
                store_path(6).write_text("Stale notes")
                with self.assertRaisesRegex(ValueError, "Stale"):
                    active("1.1.0", "7", "Elm", artifact_only=True)
            finally:
                os.chdir(root)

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
        with self.assertRaisesRegex(ValueError, "tagged"):
            plan(PATH)
        Path(PATH).write_text(HEADER + "Changed notes.")
        with self.assertRaisesRegex(ValueError, "Published record"):
            active("1.0.1", "6", "Aspen", artifact_only=True)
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
                    from package_release import filename
                    self.assertEqual(item.title, f"Texto {tree} {version}")
                    self.assertIn(f"/blob/{tag}/docs/installation.md", item.preview(rev, 3))
                    self.assertEqual(filename(data), f"Texto-{tag}.apk")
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
