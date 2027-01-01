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
from test_release_gate import Fake, ITEM, TAG, SHA, PIN, DIGEST
from manifest import create
from datetime import datetime, timezone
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
                params = (mapping, encrypted, revision, package.sha(apk), TAG, public)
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
                data = dict(tag=TAG, commit=SHA)
                package.record_signature(data, "b" * 64)
            self.assertEqual(output.read_text(), "signed_sha=" + "b" * 64 + "\n")
            for item in (TAG, "a" * 40, "b" * 64, package.filename(data)):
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
            code, version = package.TOOLS["check_apk"](apk, "universal", revision)
            data = dict(tag="v"+version, commit=revision, unsigned_universal_sha256=package.sha(apk),
                        version_code=code, version_name=version)
            params = (apk, encrypted, data,
                      base64.b64encode(key.read_bytes()), password.encode(), secret)
            with self.assertRaisesRegex(ValueError, "certificate"):
                package.sign(*params)
            self.assertFalse(encrypted.exists())
            with patch.object(package, "CERT", hashlib.sha256(cert).hexdigest()):
                signed_sha = package.sign(*params)
                with tempfile.TemporaryDirectory() as bad, self.assertRaisesRegex(ValueError, "digest"):
                    package.unpack(encrypted, Path(bad), data, "0"*64, secret)
                package.unpack(encrypted, folder, data, signed_sha, secret)
                self.assertEqual((folder / "SHA256SUMS").read_text(), f"{signed_sha}  {package.filename(data)}\n")

    def test_publish(self):
        data = create(ITEM, SHA, PIN, "100/1", "101/1", "102/1", DIGEST)
        for failure in ("hidden", "body", "assets", "bytes", "expired", "moved", "replaced", None):
            with self.subTest(failure=failure), tempfile.TemporaryDirectory() as tmp:
                folder = Path(tmp)
                for name in (package.filename(data), "SHA256SUMS"):
                    (folder / name).write_bytes(b"test")
                client = Publisher(SHA, TAG, PIN, failure)
                args = (folder, (data, ITEM, [], PIN), "123", client, client.command)
                if failure:
                    with self.assertRaises(ValueError):
                        publish(*args)
                    self.assertEqual(client.promoted, failure == "replaced")
                else:
                    publish(*args)
                    self.assertTrue(client.promoted)


class Publisher(Fake):
    def __init__(self, sha, tag, oid, failure=None):
        super().__init__(sha)
        self.tags[tag] = sha, oid
        self.failure = failure
        self.promoted = False
        if failure == "hidden":
            self.releases.append(dict(tag_name=tag, draft=True, prerelease=False))

    def get(self, path):
        if path == "actions/runs/123":
            return dict(created_at="2000-01-01T00:00:00Z" if self.failure == "expired"
                        else datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"))
        if path == "releases/latest":
            return self.releases[-1]
        return super().get(path)

    def command(self, *args):
        if args[:2] == ("release", "create"):
            assert "--draft" in args and "--verify-tag" in args
            self.assets = {Path(p).name: Path(p).read_bytes() for p in args[3:5]}
            release = dict(id=7, draft=True, prerelease=False, tag_name=args[2],
                           name=args[args.index("--title")+1], body=args[-1],
                           assets=[dict(id=i, name=n, state="uploaded") for i, n in enumerate(self.assets)])
            if self.failure == "body":
                release["body"] += "edited"
            if self.failure == "assets":
                release["assets"].pop()
            self.releases.append(release)
        elif args[:2] == ("release", "download"):
            for name, content in self.assets.items():
                (Path(args[-1]) / name).write_bytes(b"bad" if self.failure == "bytes" else content)
            if self.failure == "moved":
                self.sha = PIN
        else:
            assert "PATCH" in args and "make_latest=true" in args
            self.promoted = True
            self.releases[-1]["draft"] = False
            if self.failure == "replaced":
                self.releases[-1] = dict(self.releases[-1], assets=[
                    dict(asset, id=asset["id"] + 10) for asset in self.releases[-1]["assets"]])
            return json.dumps(self.releases[-1])
