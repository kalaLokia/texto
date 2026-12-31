"""Publisher only. Never retry a mutation or reuse an existing draft."""
from datetime import datetime, timedelta, timezone
import json
import os
from pathlib import Path
import subprocess
import tempfile

from hosted import GitHub, history
from manifest import REPO, require
from package_release import filename, unpack
from release_gate import production


def gh(*args):
    return subprocess.check_output(["gh", *args], text=True)


def window(client, run):
    created = client.get(f"actions/runs/{run}")["created_at"]
    age = datetime.now(timezone.utc) - datetime.fromisoformat(created.replace("Z", "+00:00"))
    require(timedelta() <= age < timedelta(hours=24), "Approval expired")


def publish(folder, verified, run, client, command=gh):
    data, item, prior, oid = verified
    revision, tag = data["commit"], data["tag"]
    body = item.preview(revision, run)
    assets = [folder / filename(data), folder / "SHA256SUMS"]

    def inspect(draft, expected=None):
        window(client, run)
        release = history(client, revision, tag, prior, oid, draft)
        if draft is None:
            return
        require(release["name"] == item.title and release["body"] == body and
                sorted(a["name"] for a in release["assets"]) == sorted(p.name for p in assets)
                and all(a["state"] == "uploaded" for a in release["assets"]),
                "Unexpected release notes or assets")
        if expected:
            require(release["id"] == expected["id"] and
                    sorted((a["name"], a["id"]) for a in release["assets"]) ==
                    sorted((a["name"], a["id"]) for a in expected["assets"]), "Draft changed")
        return release

    inspect(None)
    command("release", "create", tag, *map(str, assets), "--repo", REPO, "--verify-tag",
            "--draft", "--latest=false", "--title", item.title, "--notes", body)
    draft = inspect(True)
    with tempfile.TemporaryDirectory() as tmp:
        command("release", "download", tag, "--repo", REPO, "--dir", tmp)
        for asset in assets:
            require((Path(tmp) / asset.name).read_bytes() == asset.read_bytes(), "Upload mismatch")
    inspect(True, draft)
    result = json.loads(command("api", "--method", "PATCH", f"repos/{REPO}/releases/{draft['id']}",
                                "-F", "draft=false", "-F", "prerelease=false", "-f", "make_latest=true"))
    final = inspect(False, draft)
    require(result["id"] == final["id"] == draft["id"] == client.get("releases/latest")["id"],
            "Inspect publication state manually")


if __name__ == "__main__":
    os.umask(0o077)
    client = GitHub()
    secret = os.environ.pop("TRANSFER_SECRET").encode()
    verified = production(client)
    with tempfile.TemporaryDirectory() as tmp:
        unpack(Path("incoming/release.gpg"), Path(tmp), verified[0], os.environ["SIGNED_SHA"], secret)
        publish(Path(tmp), verified, os.environ["GITHUB_RUN_ID"], client)
