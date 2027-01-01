"""Rehearse universal APK packaging with throwaway keys. Never publish."""
import argparse
import hashlib
import os
from pathlib import Path
import re
import runpy
import secrets
import subprocess
import tempfile
import zipfile

from apksigcopier import do_copy

from release.prepare import active, records

release = runpy.run_path(str(Path(__file__).with_name("sign-apks.py")))
tools = release["TOOLS"]
output = release["output"]
apk = release["OUTPUTS"] / "apk/release/app-universal-release-unsigned.apk"


def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def fingerprint(path):
    report = output(tools / "apksigner", "verify", "--verbose", "--print-certs", path)
    fingerprints = set(re.findall(r"certificate SHA-256 digest: ([a-f0-9]{64})", report))
    if len(fingerprints) != 1 or "Number of signers: 1" not in report.splitlines():
        raise ValueError("unexpected signers")
    return fingerprints.pop()


def sign(folder, name):
    key = folder / (name + ".p12")
    signed = folder / (name + ".apk")
    env = dict(os.environ, REHEARSAL_PASSWORD=secrets.token_hex(32))
    subprocess.run([
        "keytool", "-genkeypair", "-keystore", key, "-alias", "temporary",
        "-storepass:env", "REHEARSAL_PASSWORD", "-dname", "CN=Disposable Texto rehearsal",
        "-keyalg", "RSA", "-keysize", "2048", "-validity", "2",
    ], env=env, check=True)
    subprocess.run([
        tools / "apksigner", "sign", "--ks", key, "--ks-pass", "env:REHEARSAL_PASSWORD",
        *release["SIGN_OPTIONS"], "--out", signed, apk,
    ], env=env, check=True)
    certificate = subprocess.check_output([
        "keytool", "-exportcert", "-keystore", key, "-alias", "temporary",
        "-storepass:env", "REHEARSAL_PASSWORD",
    ], env=env)
    return signed, hashlib.sha256(certificate).hexdigest()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("revision")
    parser.add_argument("sha256")
    args = parser.parse_args()
    if output("git", "rev-parse", "HEAD") != args.revision or digest(apk) != args.sha256:
        raise SystemExit("Review inputs differ")
    code, version = release["check_apk"](apk, "universal", args.revision)
    tag = "v" + version
    notes = Path("fastlane/metadata/android/en-US/changelogs") / (code + ".txt")
    items = records()
    active(version, code, items[-1].codename if items else "Aspen", artifact_only=True)
    previous_code = items[-2].build if len(items) > 1 else (5 if items else 4)
    published = ["v0.1.0"]
    if items:
        published.extend(["v1.0.0", *("v" + item.version for item in items[:-1])])
    with tempfile.TemporaryDirectory() as directory:
        folder = Path(directory)
        candidate, expected = sign(folder, "candidate")
        replay = folder / "replay.apk"
        do_copy(str(candidate), str(apk), str(replay))
        if digest(candidate) != digest(replay) or fingerprint(replay) != expected:
            raise ValueError("Signature replay mismatch")
        print("Verified byte-identical signature replay")
        other, _ = sign(folder, "other")
        archive = folder / "rehearsal.zip"

        def package(ref=tag, previous=previous_code, used=published, tests=True,
                    reviewed=args.sha256, signed=candidate):
            if not tests:
                raise ValueError("failed tests")
            if ref != tag or not re.fullmatch(r"v[0-9]+\.[0-9]+\.[0-9]+", tag):
                raise ValueError("bad tag")
            if int(code) <= previous or ref in used:
                raise ValueError("duplicate version")
            if digest(apk) != reviewed:
                raise ValueError("changed digest")
            if fingerprint(signed) != expected:
                raise ValueError("wrong key")
            if release["check_apk"](signed, "universal", args.revision) != (code, version):
                raise ValueError("wrong version")
            filename = f"texto-{version}-universal-REHEARSAL.apk"
            with zipfile.ZipFile(archive, "x") as bundle:
                bundle.write(signed, filename)
                bundle.write(notes, "NOTES.txt")
                bundle.writestr("SHA256SUMS", f"{digest(signed)}  {filename}\n")
            with zipfile.ZipFile(archive) as bundle:
                checksum = hashlib.sha256(bundle.read(filename)).hexdigest()
                if bundle.testzip() or bundle.read("SHA256SUMS").decode() != f"{checksum}  {filename}\n":
                    raise RuntimeError("bad package")

        for reason, changes in [
            ("bad tag", dict(ref="v0.1.0")), ("bad tag", dict(ref="v1.0.1-beta.1")),
            ("duplicate version", dict(previous=int(code))), ("duplicate version", dict(used=(tag,))),
            ("failed tests", dict(tests=False)), ("changed digest", dict(reviewed="0" * 64)),
            ("wrong key", dict(signed=other)),
        ]:
            try:
                package(**changes)
            except ValueError as error:
                if str(error) != reason or archive.exists():
                    raise
                print("Rejected", reason)
            else:
                raise RuntimeError("Accepted " + reason)
        package()
        print("Verified disposable package", tag, args.revision, args.sha256)


if __name__ == "__main__":
    main()
