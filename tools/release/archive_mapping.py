"""Encrypt the exact R8 mapping with the maintainer's public encryption key."""
import hashlib
import os
from pathlib import Path
import re
import subprocess
import tempfile
import zipfile

from manifest import require


def archive(mapping, target, revision, digest, tag, public_key, fingerprint):
    require(re.fullmatch("[0-9A-F]{40}", fingerprint), "Invalid mapping recipient")
    require(re.fullmatch("[0-9a-f]{40}", revision) and re.fullmatch("[0-9a-f]{64}", digest),
            "Invalid mapping metadata")
    require(mapping.is_file() and mapping.stat().st_size > 0, "Missing R8 mapping")
    mapping_hash = hashlib.sha256(mapping.read_bytes()).hexdigest()
    with tempfile.TemporaryDirectory() as tmp:
        bundle = Path(tmp) / "mapping.zip"
        with zipfile.ZipFile(bundle, "x", compression=zipfile.ZIP_DEFLATED) as out:
            out.write(mapping, "mapping.txt")
            out.writestr("SHA256SUMS", f"{mapping_hash}  mapping.txt\n")
            out.writestr("release.txt", f"tag={tag}\ncommit={revision}\nunsigned_sha256={digest}\n")
        gpg = ["gpg", "--no-options", "--homedir", tmp, "--batch", "--no-auto-key-locate"]
        subprocess.run([*gpg, "--import"], input=public_key, check=True)
        subprocess.run([*gpg, "--trust-model", "always", "--recipient", fingerprint,
                        "--output", target, "--encrypt", bundle], check=True)
    return hashlib.sha256(target.read_bytes()).hexdigest()


if __name__ == "__main__":
    os.umask(0o077)
    checksum = archive(Path("app/build/outputs/mapping/release/mapping.txt"),
                       Path("mapping.zip.gpg"), os.environ["GITHUB_SHA"], os.environ["DIGEST"],
                       os.environ["GITHUB_REF_NAME"], os.environ["MAPPING_PUBLIC_KEY"].encode(), os.environ["MAPPING_FINGERPRINT"])
    with open(os.environ["GITHUB_STEP_SUMMARY"], "a", encoding="utf-8") as summary:
        print(f"Encrypted R8 archive SHA-256 `{checksum}`\n\n"
              "Download, restore and retain privately before approving signing.", file=summary)
