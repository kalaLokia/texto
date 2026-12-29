"""Stage, redownload and verify the first beta before making it public."""
import json
import os
from pathlib import Path
import subprocess
import tempfile

from manifest import CERT, REPO, TAG, require
from package_beta import NAME, unpack


def gh(*args):
    return subprocess.check_output(["gh", *args], text=True)


def publish(folder, revision, run_id, expected_tag, command=gh):
    repo = f"repos/{REPO}"

    def check_refs():
        for ref, expected in (("heads/main", revision), ("tags/" + TAG, expected_tag)):
            current = json.loads(command("api", f"{repo}/git/ref/{ref}"))
            require(current["object"]["sha"] == expected, "Release ref changed")

    check_refs()
    require(json.loads(command("api", repo + "/releases?per_page=1")) == [], "Release already exists")
    notes = Path(__file__).with_name("aspen.md").read_text(encoding="utf-8")
    notes += (f"\nCertificate SHA-256 `{CERT}`\n\n[Source](https://github.com/{REPO}/tree/{revision})"
              f" · [Build](https://github.com/{REPO}/actions/runs/{run_id})\n")
    assets = (folder / NAME, folder / "SHA256SUMS")
    command("release", "create", TAG, *map(str, assets), "--repo", REPO, "--verify-tag",
            "--draft", "--prerelease", "--latest=false", "--title", "Texto Aspen Beta 1",
            "--notes", notes)
    draft, = json.loads(command("api", repo + "/releases"))
    require(draft["draft"] and draft["prerelease"] and draft["tag_name"] == TAG,
            "Unexpected draft")
    require(sorted(a["name"] for a in draft["assets"]) == sorted(f.name for f in assets),
            "Unexpected asset list")
    with tempfile.TemporaryDirectory() as tmp:
        command("release", "download", TAG, "--repo", REPO, "--dir", tmp)
        for asset in assets:
            require((Path(tmp) / asset.name).read_bytes() == asset.read_bytes(), "Upload mismatch")
    check_refs()
    result = json.loads(command("api", "--method", "PATCH", f"{repo}/releases/{draft['id']}",
                                "-F", "draft=false", "-F", "prerelease=true", "-f", "make_latest=false"))
    require(result["tag_name"] == TAG and result["prerelease"] and not result["draft"],
            "Check publication state manually")


if __name__ == "__main__":
    os.umask(0o077)
    with tempfile.TemporaryDirectory() as tmp:
        revision = os.environ["GITHUB_SHA"]
        unpack(Path("incoming/beta.gpg"), Path(tmp), revision, os.environ["SIGNED_SHA"],
               os.environ.pop("TRANSFER_SECRET").encode())
        tag = subprocess.check_output(["git", "rev-parse", "refs/tags/" + TAG], text=True).strip()
        publish(Path(tmp), revision, os.environ["GITHUB_RUN_ID"], tag)
