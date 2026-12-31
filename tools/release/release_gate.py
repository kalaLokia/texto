"""Read-only validation shared by protected jobs and rehearsal."""
import json
import os
from pathlib import Path
import re
import runpy
import sys

from hosted import GitHub, history, verify_runs
from manifest import (HISTORY, REPO, SHA, blob, git, require, validate_apk,
                      verified_tag, verify_signature)


def trust(revision, clean=True):
    tools = os.environ["RELEASE_TOOLS_SHA"]
    require(re.fullmatch(SHA, revision) and tools != revision and git("rev-parse", "HEAD") == tools,
            "Wrong tools checkout")
    if clean:
        require(not git("status", "--porcelain", "--ignored"), "Dirty tools checkout")
    key = os.environ["RELEASE_PUBLIC_KEY"].encode()
    signer = os.environ["RELEASE_SIGNER_FINGERPRINT"]
    verify_signature("commit", tools, key, signer)
    return tools, key, signer


def prior_history(revision, prior, key, signer):
    for tag, (commit, oid) in HISTORY.items():
        require(git("rev-parse", "refs/tags/" + tag) == oid and
                git("rev-parse", oid + "^{commit}") == commit, "Moved historical tag")
        verify_signature("tag", oid, key, signer)
    for item in prior:
        tag = "v" + item.version
        commit = git("rev-parse", "refs/tags/" + tag + "^{commit}")
        verified_tag(tag, commit, key, signer, None, historical=True)
        path = f"docs/releases/{tag}.md"
        require(blob(commit, path) == blob(revision, path),
                "Changed prior release")


def production(client):
    env = os.environ
    tag, revision = env["APPROVED_TAG"], env["GITHUB_SHA"]
    require(env["GITHUB_REPOSITORY"] == REPO and env["GITHUB_REF"] == "refs/tags/" + tag
            and env["GITHUB_EVENT_NAME"] == "workflow_dispatch" and env["ENABLED"] == "true"
            and revision == env["APPROVED_SHA"], "Unexpected release event")
    tools, key, signer = trust(revision, clean=False)
    data, item, prior, oid = verified_tag(tag, revision, key, signer, tools)
    prior_history(revision, prior, key, signer)
    verify_runs(client, data)
    history(client, revision, tag, prior, oid)
    return data, item, prior, oid


def main():
    data, item, _, _ = production(GitHub())
    if len(sys.argv) == 2:
        helpers = runpy.run_path(str(Path(__file__).resolve().parents[1] / "sign-apks.py"))
        validate_apk(data, sys.argv[1], helpers["check_apk"])
    else:
        require(len(sys.argv) == 1, "Unexpected arguments")
    Path(os.environ["RUNNER_TEMP"], "verified.json").write_text(json.dumps(data))
    with open(os.environ["GITHUB_OUTPUT"], "a", encoding="utf-8") as out:
        print("digest=" + data["unsigned_universal_sha256"], file=out)
    print("Verified", item.title, data["commit"])


if __name__ == "__main__":
    main()
