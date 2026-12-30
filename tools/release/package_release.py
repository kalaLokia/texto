"""Sign on a dedicated runner, then verify again on the publication runner."""
import base64
import hashlib
import os
from pathlib import Path
import re
import runpy
import subprocess
import sys
import tempfile

from manifest import CERT, CODE, TAG, require, validate_apk

TOOLS = runpy.run_path(str(Path(__file__).resolve().parents[1] / "sign-apks.py"))
SIGNER = TOOLS["TOOLS"] / "apksigner"
NAME = f"Texto-{TAG}.apk"


def sha(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def check_signed(apk, revision):
    report = TOOLS["output"](SIGNER, "verify", "--verbose", "--print-certs", apk)
    fingerprints = re.findall(r"certificate SHA-256 digest: ([a-f0-9]{64})", report)
    require("Number of signers: 1" in report.splitlines() and fingerprints == [CERT],
            "Unexpected release certificate")
    require(TOOLS["check_apk"](apk, "universal", revision) == (CODE, TAG[1:]), "Wrong signed APK")


def transfer(source, target, password, decrypt=False):
    require(len(password) >= 32 and b"\n" not in password, "Invalid transfer secret")
    with tempfile.TemporaryDirectory() as home:
        operation = ["--decrypt"] if decrypt else ["--symmetric", "--cipher-algo", "AES256"]
        subprocess.run(["gpg", "--homedir", home, "--batch", "--pinentry-mode", "loopback",
                        "--passphrase-fd", "0", "--output", target, *operation, source],
                       input=password + b"\n", check=True)


def sign(source, output, revision, digest, encoded, password, transfer_secret):
    validate_apk(dict(commit=revision, unsigned_universal_sha256=digest,
                      version_code=CODE, version_name=TAG[1:]), source, TOOLS["check_apk"])
    require(password and b"\n" not in password, "Invalid signing credentials")
    with tempfile.TemporaryDirectory() as tmp:
        key = Path(tmp) / "release.jks"
        apk = Path(tmp) / NAME
        key.write_bytes(base64.b64decode(encoded, validate=True))
        subprocess.run([SIGNER, "sign", "--ks", key, "--ks-key-alias", TOOLS["ALIAS"],
                        "--ks-pass", "stdin", "--key-pass", "stdin", *TOOLS["SIGN_OPTIONS"],
                        "--out", apk, source], input=(password + b"\n") * 2, check=True)
        check_signed(apk, revision)
        transfer(apk, output, transfer_secret)
        return sha(apk)


def unpack(source, folder, revision, expected, transfer_secret):
    apk = folder / NAME
    transfer(source, apk, transfer_secret, decrypt=True)
    require(sha(apk) == expected, "Signed APK digest changed")
    check_signed(apk, revision)
    (folder / "SHA256SUMS").write_text(f"{expected}  {NAME}\n", encoding="ascii")


def record_signature(revision, digest):
    with open(os.environ["GITHUB_OUTPUT"], "a", encoding="ascii") as out:
        print(f"signed_sha={digest}", file=out)
    with open(os.environ["GITHUB_STEP_SUMMARY"], "a", encoding="utf-8") as summary:
        print(f"### Signed APK for `{TAG}`\n\nCommit `{revision}`\n\n"
              f"SHA-256 `{digest}`  \nFile `{NAME}`", file=summary)


if __name__ == "__main__":
    os.umask(0o077)
    require(sys.argv[1:] == ["sign"], "Expected sign mode")
    result = sign(Path("incoming/universal.apk"), Path("release.gpg"), os.environ["GITHUB_SHA"],
                  os.environ["DIGEST"], os.environ.pop("KEYSTORE_BASE64"),
                  os.environ.pop("KEYSTORE_PASSWORD").encode(),
                  os.environ.pop("TRANSFER_SECRET").encode())
    record_signature(os.environ["GITHUB_SHA"], result)
