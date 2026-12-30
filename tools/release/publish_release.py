"""Stage, redownload and verify the first stable release before making it public."""
import json
import os
from pathlib import Path
import subprocess
import tempfile

from release_gate import check_history
from manifest import CERT, REPO, TAG, require
from package_release import NAME, unpack


def gh(*args):
    return subprocess.check_output(["gh", *args], text=True)


def publish(folder, revision, run_id, expected_tag, command=gh):
    repo = f"repos/{REPO}"

    def check_refs():
        for ref, expected in (("heads/main", revision), ("tags/" + TAG, expected_tag)):
            current = json.loads(command("api", f"{repo}/git/ref/{ref}"))
            require(current["object"]["sha"] == expected, "Release ref changed")

    check_refs()
    check_history(json.loads(command("api", repo + "/releases?per_page=100")))
    notes = Path(__file__).with_name("aspen.md").read_text(encoding="utf-8")
    notes += (f"\nCertificate SHA-256 `{CERT}`\n\n[Source](https://github.com/{REPO}/tree/{revision})"
              f" · [Build](https://github.com/{REPO}/actions/runs/{run_id})\n")
    assets = (folder / NAME, folder / "SHA256SUMS")
    command("release", "create", TAG, *map(str, assets), "--repo", REPO, "--verify-tag",
            "--draft", "--latest=false", "--title", "Texto Aspen 1.0.0",
            "--notes", notes)
    releases = json.loads(command("api", repo + "/releases?per_page=100"))
    check_history([r for r in releases if r["tag_name"] != TAG])
    draft, = [r for r in releases if r["tag_name"] == TAG]
    require(draft["draft"] and not draft["prerelease"] and draft["tag_name"] == TAG,
            "Unexpected draft")
    require(sorted(a["name"] for a in draft["assets"]) == sorted(f.name for f in assets),
            "Unexpected asset list")
    with tempfile.TemporaryDirectory() as tmp:
        command("release", "download", TAG, "--repo", REPO, "--dir", tmp)
        for asset in assets:
            require((Path(tmp) / asset.name).read_bytes() == asset.read_bytes(), "Upload mismatch")
    check_refs()
    result = json.loads(command("api", "--method", "PATCH", f"{repo}/releases/{draft['id']}",
                                "-F", "draft=false", "-F", "prerelease=false", "-f", "make_latest=true"))
    require(result["tag_name"] == TAG and not result["prerelease"] and not result["draft"],
            "Check publication state manually")


if __name__ == "__main__":
    os.umask(0o077)
    with tempfile.TemporaryDirectory() as tmp:
        revision = os.environ["GITHUB_SHA"]
        unpack(Path("incoming/release.gpg"), Path(tmp), revision, os.environ["SIGNED_SHA"],
               os.environ.pop("TRANSFER_SECRET").encode())
        tag = subprocess.check_output(["git", "rev-parse", "refs/tags/" + TAG], text=True).strip()
        publish(Path(tmp), revision, os.environ["GITHUB_RUN_ID"], tag)
