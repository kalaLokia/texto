"""Read-only release checks for the first stable Aspen release. No signing key required."""
import json
import os
from pathlib import Path
import runpy
import subprocess
import sys

from manifest import PREVIOUS_COMMIT, PREVIOUS_TAG, REPO, TAG, require, validate_apk, verified_tag


def api(path):
    return json.loads(subprocess.check_output(["gh", "api", f"repos/{REPO}/{path}"]))


def check_history(releases):
    require(len(releases) == 1, "Expected only the published beta")
    beta = releases[0]
    require(beta["tag_name"] == PREVIOUS_TAG and beta["prerelease"] and not beta["draft"],
            "Unexpected release history")


def hosted_checks(data, get=api):
    revision = data["commit"]
    require(get("git/ref/heads/main")["object"]["sha"] == revision, "Main moved")
    check_history(get("releases?per_page=100"))
    tags = get("tags?per_page=100")
    require(len(tags) == 2 and {t["name"]: t["commit"]["sha"] for t in tags} ==
            {PREVIOUS_TAG: PREVIOUS_COMMIT, TAG: revision}, "Unexpected tag history")
    for key, active, skipped in (
        ("unsigned_run", "Record unsigned universal APK digest", "Exercise disposable signing and packaging"),
        ("verify_run", "Exercise disposable signing and packaging", "Record unsigned universal APK digest"),
    ):
        run, attempt = data[key].split("/")
        path = f"actions/runs/{run}/attempts/{attempt}"
        info = get(path)
        require(info["path"] == ".github/workflows/rehearse.yml" and
                info["event"] == "workflow_dispatch" and info["head_branch"] == "main" and
                info["head_sha"] == revision and info["conclusion"] == "success" and
                info["head_repository"]["full_name"] == REPO, f"Invalid {key}")
        jobs = get(path + "/jobs")
        require(jobs["total_count"] == 1, "Unexpected rehearsal job count")
        job, = jobs["jobs"]
        expected_name = ("Unsigned build" if key == "unsigned_run" else
                         "Verify " + data["unsigned_universal_sha256"])
        require(job["name"] == expected_name, "Job does not match reviewed digest or mode")
        steps = {step["name"]: step["conclusion"] for step in job["steps"]}
        require(job["conclusion"] == "success" and steps.get(active) == "success"
                and steps.get(skipped) == "skipped", f"Wrong mode for {key}")


def main():
    require(os.environ["GITHUB_REPOSITORY"] == REPO and
            os.environ["GITHUB_REF"] == "refs/tags/" + TAG and
            os.environ["GITHUB_EVENT_NAME"] == "workflow_dispatch", "Unexpected release event")
    data = verified_tag(TAG, os.environ["GITHUB_SHA"],
                        os.environ["RELEASE_PUBLIC_KEY"].encode(),
                        os.environ["RELEASE_SIGNER_FINGERPRINT"])
    hosted_checks(data)
    if len(sys.argv) == 2:
        helpers = runpy.run_path(str(Path(__file__).resolve().parents[1] / "sign-apks.py"))
        validate_apk(data, sys.argv[1], helpers["check_apk"])
    elif len(sys.argv) != 1:
        raise SystemExit("Expected at most one APK path")
    with open(os.environ["GITHUB_OUTPUT"], "a", encoding="utf-8") as out:
        print("digest=" + data["unsigned_universal_sha256"], file=out)
    print("Verified manifest for", TAG, data["commit"], data["unsigned_universal_sha256"])


if __name__ == "__main__":
    main()
