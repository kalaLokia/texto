"""Exercise the release handoff offline. Never call GitHub or use a production key."""
import base64
import hashlib
import json
import os
from pathlib import Path
import secrets
import subprocess
import tempfile
import unittest
import zipfile
from unittest.mock import patch

from archive_mapping import archive
import package_release as package
from manifest import TAG
from publish_release import publish


class PackageTest(unittest.TestCase):
    def test_mapping_restore(self):
        with tempfile.TemporaryDirectory() as tmp:
            gpg = ["gpg", "--homedir", tmp, "--batch"]
            try:
                subprocess.run([*gpg, "--pinentry-mode", "loopback", "--passphrase", "",
                                "--quick-generate-key", "Test <mapping@example.invalid>",
                                "rsa2048", "encr", "1d"], check=True)
                keys = subprocess.check_output([*gpg, "--with-colons", "--list-keys"], text=True)
                fp = next(line.split(":")[9] for line in keys.splitlines() if line.startswith("fpr:"))
                public = subprocess.check_output([*gpg, "--armor", "--export", fp])
                mapping = package.TOOLS["OUTPUTS"] / "mapping/release/mapping.txt"
                apk = package.TOOLS["OUTPUTS"] / "apk/release/app-universal-release-unsigned.apk"
                revision = subprocess.check_output(["git", "rev-parse", "HEAD"], text=True).strip()
                encrypted = Path(tmp) / "mapping.zip.gpg"
                params = (mapping, encrypted, revision, package.sha(apk), public)
                with self.assertRaises(subprocess.CalledProcessError):
                    archive(*params, "0" * 40)
                self.assertFalse(encrypted.exists())
                self.assertEqual(archive(*params, fp), package.sha(encrypted))
                restored = Path(tmp) / "restored.zip"
                subprocess.run([*gpg, "--output", restored, "--decrypt", encrypted], check=True)
                with zipfile.ZipFile(restored) as files:
                    self.assertEqual(files.read("mapping.txt"), mapping.read_bytes())
                    self.assertEqual(files.read("SHA256SUMS").decode(), f"{package.sha(mapping)}  mapping.txt\n")
                    self.assertEqual(files.read("release.txt").decode(),
                                     f"tag={TAG}\ncommit={revision}\nunsigned_sha256={package.sha(apk)}\n")
            finally:
                subprocess.run(["gpgconf", "--homedir", tmp, "--kill", "gpg-agent"], check=True)

    def test_signature_summary(self):
        with tempfile.TemporaryDirectory() as tmp:
            output, summary = Path(tmp) / "outputs", Path(tmp) / "summary"
            with patch.dict(os.environ, GITHUB_OUTPUT=str(output), GITHUB_STEP_SUMMARY=str(summary)):
                package.record_signature("a" * 40, "b" * 64)
            self.assertEqual(output.read_text(), "signed_sha=" + "b" * 64 + "\n")
            for item in (TAG, "a" * 40, "b" * 64, package.NAME):
                self.assertIn(item, summary.read_text())

    def test_sign_and_transfer(self):
        apk = package.TOOLS["OUTPUTS"] / "apk/release/app-universal-release-unsigned.apk"
        revision = subprocess.check_output(["git", "rev-parse", "HEAD"], text=True).strip()
        password = secrets.token_hex(32)
        secret = secrets.token_hex(32).encode()
        with tempfile.TemporaryDirectory() as tmp:
            folder = Path(tmp)
            key = folder / "disposable.p12"
            encrypted = folder / "release.gpg"
            env = dict(os.environ, TEST_PASSWORD=password)
            args = ["-keystore", key, "-alias", package.TOOLS["ALIAS"], "-storepass:env", "TEST_PASSWORD"]
            subprocess.run(["keytool", "-genkeypair", *args, "-dname", "CN=Temporary",
                            "-keyalg", "RSA", "-keysize", "2048", "-validity", "2"], env=env, check=True)
            cert = subprocess.check_output(["keytool", "-exportcert", *args], env=env)
            params = (apk, encrypted, revision, package.sha(apk),
                      base64.b64encode(key.read_bytes()), password.encode(), secret)
            with self.assertRaisesRegex(ValueError, "certificate"):
                package.sign(*params)
            self.assertFalse(encrypted.exists())
            with patch.object(package, "CERT", hashlib.sha256(cert).hexdigest()):
                signed_sha = package.sign(*params)
                with tempfile.TemporaryDirectory() as bad, self.assertRaisesRegex(ValueError, "digest"):
                    package.unpack(encrypted, Path(bad), revision, "0"*64, secret)
                package.unpack(encrypted, folder, revision, signed_sha, secret)
                self.assertEqual((folder / "SHA256SUMS").read_text(), f"{signed_sha}  {package.NAME}\n")

    def test_publish(self):
        with tempfile.TemporaryDirectory() as tmp:
            folder = Path(tmp)
            assets = {package.NAME: b"test apk", "SHA256SUMS": b"test sums"}
            for name, data in assets.items():
                (folder / name).write_bytes(data)
            edits = []
            draft = dict(id=7, tag_name=TAG, prerelease=False, draft=True,
                         assets=[{"name": n} for n in assets])

            created = []

            def fake(*args):
                if args[:2] == ("release", "create"):
                    created.append(True)
                    self.assertNotIn("--prerelease", args)
                    self.assertTrue({"--verify-tag", "--draft", "--latest=false"} <= set(args))
                    return ""
                if args[:2] == ("release", "download"):
                    for name, data in assets.items():
                        (Path(args[-1]) / name).write_bytes(data)
                    return ""
                if args[:3] == ("api", "--method", "PATCH"):
                    self.assertIn("make_latest=true", args)
                    self.assertIn("prerelease=false", args)
                    edits.append(args)
                    return json.dumps(dict(draft, draft=False))
                if "/git/ref/" in args[1]:
                    return json.dumps({"object": {"sha": "rev" if "heads/" in args[1] else "oid"}})
                self.assertTrue(args[1].endswith("/releases?per_page=100"))
                beta = dict(tag_name="v0.1.0", prerelease=True, draft=False)
                return json.dumps([beta, draft] if created else [beta])

            with self.assertRaisesRegex(ValueError, "ref changed"):
                publish(folder, "stale", "123", "oid", fake)
            with patch.dict(assets, {package.NAME: b"altered"}), self.assertRaisesRegex(ValueError, "mismatch"):
                publish(folder, "rev", "123", "oid", fake)
            self.assertEqual(edits, [])
            created.clear()
            publish(folder, "rev", "123", "oid", fake)
            self.assertEqual(len(edits), 1)


if __name__ == "__main__":
    unittest.main()
