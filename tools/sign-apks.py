"""Check Texto's local release APKs. Only --sign accesses the production key."""
import argparse
import hashlib
import os
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
import zipfile

ROOT = Path(__file__).resolve().parents[1]
OUTPUTS = ROOT / "app/build/outputs"
SDK = Path(os.environ.get("ANDROID_HOME", Path.home() / "Library/Android/sdk"))
TOOLS = SDK / "build-tools/37.0.0"
KEYSTORE = Path.home() / ".android/keystores/texto-release.jks"
ALIAS = "texto-release"
CERT = "dfb79d4e99e11855da8e50feb817a4370f980cf3a08689b997c105bb795c51d7"
# Keep the unsigned ZIP layout reproducible when copying the signature.
SIGN_OPTIONS = ("--alignment-preserved", "true", "--v4-signing-enabled", "false")
ABIS = {"arm64-v8a", "x86_64"}


def output(*args):
    return subprocess.check_output(args, cwd=ROOT, text=True).strip()


def check_apk(path, variant, revision):
    subprocess.run([TOOLS / "zipalign", "-c", "-P", "16", "4", path], check=True)
    with zipfile.ZipFile(path) as apk:
        vcs = apk.read("META-INF/version-control-info.textproto").decode()
        if f'revision: "{revision}"' not in vcs:
            raise SystemExit(f"{path.name} needs rebuilding from {revision}")
        abis = {name.split("/")[1] for name in apk.namelist() if name.startswith("lib/") and name.endswith(".so")}
        expected = ABIS if variant == "universal" else {variant}
        if abis != expected:
            raise SystemExit(f"Unexpected ABIs in {path.name}: {abis}")
    manifest = output(TOOLS / "aapt2", "dump", "badging", path)
    version = re.match(r"package: name='xyz\.kalalokia\.texto' versionCode='(\d+)' versionName='([^']+)'", manifest)
    if not version or "application-debuggable" in manifest:
        raise SystemExit(f"Unexpected release manifest in {path.name}")
    return version.groups()


def sign_apk(source, target, password):
    signer = TOOLS / "apksigner"
    subprocess.run([
        signer, "sign", "--ks", KEYSTORE, "--ks-key-alias", ALIAS,
        "--ks-pass", "stdin", "--key-pass", "stdin", *SIGN_OPTIONS,
        "--out", target, source,
    ], input=(password + b"\n") * 2, check=True)
    report = output(signer, "verify", "--verbose", "--print-certs", target)
    fingerprints = set(re.findall(r"certificate SHA-256 digest: ([a-f0-9]{64})", report))
    if "Number of signers: 1" not in report.splitlines() or fingerprints != {CERT}:
        raise SystemExit("Unexpected signing certificate")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--baseline", action="store_true", help="Select the private upgrade test baseline")
    parser.add_argument("--sign", action="store_true", help="Sign all three APKs using macOS Keychain")
    args = parser.parse_args()
    os.umask(0o077)
    revision = output("git", "rev-parse", "HEAD")
    if args.baseline:
        code, version = "1", "1.0.0-rc1"
    else:
        from release.prepare import records, active
        items = records()
        code, version, tree = (str(items[-1].build), items[-1].version, items[-1].codename) if items else (
            "5", "1.0.0", "Aspen")
        active(version, code, tree, artifact_only=not args.sign)
    if args.sign:
        if output("git", "status", "--porcelain"):
            raise SystemExit("Production signing requires a clean checkout")
        baseline = str(args.baseline).lower()
        subprocess.run([
            "./gradlew", "--offline", "-PbundleBuild=false", f"-PupgradeBaseline={baseline}",
            ":app:assembleRelease",
        ], cwd=ROOT, check=True)
        if output("git", "rev-parse", "HEAD") != revision or output("git", "status", "--porcelain"):
            raise SystemExit("Checkout changed during build")
    with tempfile.TemporaryDirectory(dir=OUTPUTS) as folder:
        staging = Path(folder)
        release = staging / "release"
        release.mkdir()
        sources = []
        for variant in sorted(ABIS | {"universal"}):
            name = f"app-{variant}-release-unsigned.apk"
            source = staging / name
            shutil.copyfile(OUTPUTS / "apk/release" / name, source)
            if check_apk(source, variant, revision) != (code, version):
                raise SystemExit(f"Expected Texto {version} ({code}) in {name}")
            sources.append(source)
        print(f"Checked {len(sources)} APKs for Texto {version} ({code}) at {revision}")
        if not args.sign:
            return
        destination = OUTPUTS / "private-apks" / f"{code}-{revision}"
        destination.parent.mkdir(exist_ok=True)
        if destination.exists():
            raise SystemExit(f"Already signed into {destination}")
        shutil.copyfile(OUTPUTS / "mapping/release/mapping.txt", release / "mapping.txt")
        password = subprocess.check_output([
            "/usr/bin/security", "find-generic-password", "-s", "xyz.kalalokia.texto.release",
            "-a", ALIAS, "-w",
        ]).rstrip(b"\n")
        checksums = []
        for source in sources:
            target = release / source.name.replace("app-", f"texto-{version}-").replace("-unsigned", "")
            sign_apk(source, target, password)
            if check_apk(target, variant, revision) != (code, version):
                raise SystemExit(f"Unexpected signed version in {target.name}")
            checksums.append(f"{hashlib.sha256(target.read_bytes()).hexdigest()}  {target.name}\n")
        (release / "SHA256SUMS").write_text("".join(checksums))
        release.rename(destination)
        print(destination)


if __name__ == "__main__":
    main()
