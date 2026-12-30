"""Offline tests. All tags, repositories and signing keys are temporary."""
import os
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest.mock import patch

from release_gate import hosted_checks
from manifest import PREVIOUS_COMMIT, PREVIOUS_TAG, CERT, REPO, TAG, parse, validate_apk, verified_tag

SHA = "a" * 40
TEXT = f"""repository={REPO}
source_ref=refs/heads/main
commit={SHA}
channel=stable
tag={TAG}
package=xyz.kalalokia.texto
version_name=1.0.0
version_code=5
unsigned_universal_sha256={'b' * 64}
unsigned_run=101/1
verify_run=102/1
certificate_sha256={CERT}
"""


def fixture(path):
    if path == "git/ref/heads/main":
        return {"object": {"sha": SHA}}
    if path.startswith("releases?"):
        return [dict(tag_name=PREVIOUS_TAG, prerelease=True, draft=False)]
    if path.startswith("tags?"):
        return [{"name": PREVIOUS_TAG, "commit": {"sha": PREVIOUS_COMMIT}},
                {"name": TAG, "commit": {"sha": SHA}}]
    if path.endswith("/jobs"):
        a, b = ("success", "skipped") if "/101/" in path else ("skipped", "success")
        name = "Unsigned build" if "/101/" in path else "Verify " + "b" * 64
        return {"total_count": 1, "jobs": [{"name": name, "conclusion": "success", "steps": [
            {"name": "Record unsigned universal APK digest", "conclusion": a},
            {"name": "Exercise disposable signing and packaging", "conclusion": b}]}]}
    return {"path": ".github/workflows/rehearse.yml", "event": "workflow_dispatch",
            "head_branch": "main", "head_sha": SHA, "conclusion": "success",
            "head_repository": {"full_name": REPO}}


class ReleaseGateTest(unittest.TestCase):
    def test_manifest(self):
        for old, new in [(SHA, "c"*40), ("stable", "beta"), ("=5", "=4"),
                         ("102/1", "101/2"), ("101/1", "../1"), (CERT, "0"*64),
                         (TAG, "v0.1.0"), ("texto\nversion", "texto.device\nversion")]:
            with self.subTest(old=old), self.assertRaises(ValueError):
                parse(TEXT.replace(old, new, 1), SHA, TAG)
        with self.assertRaises(ValueError):
            parse(TEXT + "channel=stable\n", SHA, TAG)

    def test_hosted(self):
        data = parse(TEXT, SHA, TAG)
        hosted_checks(data, fixture)
        with self.assertRaisesRegex(ValueError, "digest"):
            hosted_checks(dict(data, unsigned_universal_sha256="f" * 64), fixture)
        for path, change in [
            ("git/ref/heads/main", {"object": {"sha": "c"*40}}),
            ("releases?per_page=100", []),
            ("releases?per_page=100", [dict(tag_name=PREVIOUS_TAG, prerelease=False, draft=False)]),
            ("releases?per_page=100", fixture("releases?") * 2),
            ("tags?per_page=100", []),
            ("tags?per_page=100", fixture("tags?") + [{"name": "v1.0.0"}]),
            ("actions/runs/101/attempts/1", {"conclusion": "failure"}),
            ("actions/runs/102/attempts/1", {"head_branch": "other"}),
            ("actions/runs/102/attempts/1/jobs", fixture("actions/runs/101/attempts/1/jobs")),
        ]:
            def changed(endpoint):
                value = fixture(endpoint)
                if endpoint != path:
                    return value
                return {**value, **change} if isinstance(change, dict) else change
            with self.subTest(path=path), self.assertRaises(ValueError):
                hosted_checks(data, changed)

    def test_changed_bytes(self):
        with self.assertRaisesRegex(ValueError, "Unreviewed"):
            validate_apk(parse(TEXT, SHA, TAG), __file__, self.fail)

    def test_signed_tag(self):
        with tempfile.TemporaryDirectory() as folder, patch.dict(os.environ, {
            "GNUPGHOME": folder, "GIT_CONFIG_GLOBAL": os.devnull,
            "GIT_CONFIG_NOSYSTEM": "1"
        }):
            repo = Path(folder) / "repo"
            repo.mkdir()
            original = Path.cwd()
            os.chdir(repo)
            try:
                def run(*args):
                    return subprocess.check_output(args, text=True).strip()
                run("git", "init", "-q")
                run("git", "config", "user.name", "Test")
                run("git", "config", "user.email", "test@example.invalid")
                run("git", "commit", "-q", "--allow-empty", "-m", "Disposable")
                rev = run("git", "rev-parse", "HEAD")
                run("gpg", "--batch", "--pinentry-mode", "loopback", "--passphrase", "",
                    "--quick-generate-key", "Test <test@example.invalid>", "ed25519", "sign", "1d")
                fp = next(line.split(":")[9] for line in run("gpg", "--with-colons",
                          "--list-keys").splitlines() if line.startswith("fpr:"))
                key = run("gpg", "--armor", "--export", fp).encode()
                run("git", "tag", "-s", "-u", fp, TAG, "-m", TEXT.replace(SHA, rev))
                self.assertEqual(verified_tag(TAG, rev, key, fp)["commit"], rev)
                with self.assertRaises(ValueError):
                    verified_tag(TAG, rev, key, "0"*40)
                with self.assertRaises(ValueError):
                    verified_tag(TAG, SHA, key, fp)
            finally:
                os.chdir(original)
                run("gpgconf", "--kill", "gpg-agent")


if __name__ == "__main__":
    unittest.main()
