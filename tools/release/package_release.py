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

from manifest import CERT, require, validate_apk

TOOLS = runpy.run_path(str(Path(__file__).resolve().parents[1] / "sign-apks.py"))
SIGNER = TOOLS["TOOLS"] / "apksigner"


def filename(data):
    return f"Texto-{data['tag']}.apk"


def sha(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def check_signed(apk, data):
    report = TOOLS["output"](SIGNER, "verify", "--verbose", "--print-certs", apk)
    fingerprints = re.findall(r"certificate SHA-256 digest: ([a-f0-9]{64})", report)
    require("Number of signers: 1" in report.splitlines() and fingerprints == [CERT],
            "Unexpected release certificate")
    require(TOOLS["check_apk"](apk, "universal", data["commit"]) == (data["version_code"], data["version_name"]), "Wrong signed APK")


def transfer(source, target, password, decrypt=False):
    require(len(password) >= 32 and b"\n" not in password, "Invalid transfer secret")
    with tempfile.TemporaryDirectory() as home:
        operation = ["--decrypt"] if decrypt else ["--symmetric", "--cipher-algo", "AES256"]
        subprocess.run(["gpg", "--homedir", home, "--batch", "--pinentry-mode", "loopback",
                        "--passphrase-fd", "0", "--output", target, *operation, source],
                       input=password + b"\n", check=True)


def sign(source, output, data, encoded, password, transfer_secret):
    validate_apk(data, source, TOOLS["check_apk"])
    require(password and b"\n" not in password, "Invalid signing credentials")
    with tempfile.TemporaryDirectory() as tmp:
        key = Path(tmp) / "release.jks"
        apk = Path(tmp) / filename(data)
        key.write_bytes(base64.b64decode(encoded, validate=True))
        subprocess.run([SIGNER, "sign", "--ks", key, "--ks-key-alias", TOOLS["ALIAS"],
                        "--ks-pass", "stdin", "--key-pass", "stdin", *TOOLS["SIGN_OPTIONS"],
                        "--out", apk, source], input=(password + b"\n") * 2, check=True)
        check_signed(apk, data)
        transfer(apk, output, transfer_secret)
        return sha(apk)


def unpack(source, folder, data, expected, transfer_secret):
    apk = folder / filename(data)
    transfer(source, apk, transfer_secret, decrypt=True)
    require(sha(apk) == expected, "Signed APK digest changed")
    check_signed(apk, data)
    (folder / "SHA256SUMS").write_text(f"{expected}  {filename(data)}\n", encoding="ascii")


def record_signature(data, digest):
    with open(os.environ["GITHUB_OUTPUT"], "a", encoding="ascii") as out:
        print(f"signed_sha={digest}", file=out)
    with open(os.environ["GITHUB_STEP_SUMMARY"], "a", encoding="utf-8") as summary:
        print(f"### Signed APK for `{data['tag']}`\n\nCommit `{data['commit']}`\n\n"
              f"SHA-256 `{digest}`  \nFile `{filename(data)}`", file=summary)


if __name__ == "__main__":
    os.umask(0o077)
    require(sys.argv[1:] == ["sign"], "Expected sign mode")
    import json
    data = json.loads(Path(os.environ["RUNNER_TEMP"], "verified.json").read_text())
    result = sign(Path("incoming/universal.apk"), Path("release.gpg"), data,
                  os.environ.pop("KEYSTORE_BASE64"), os.environ.pop("KEYSTORE_PASSWORD").encode(),
                  os.environ.pop("TRANSFER_SECRET").encode())
    record_signature(data, result)
