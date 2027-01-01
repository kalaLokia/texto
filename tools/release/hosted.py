"""GitHub reads are retryable. Mutations are always single-shot."""
from datetime import datetime, timedelta, timezone
import json
import re
import subprocess
import time

from manifest import REPO, HISTORY, PREVIOUS_TAG, git, require

URL = f"https://github.com/{REPO}/actions/runs/"
UNSIGNED = "Record unsigned universal APK digest"
VERIFY = "Exercise disposable signing and packaging"


class GitHub:
    def request(self, path, body=None):
        command = ["gh", "api", "--hostname", "github.com", "-H",
                   "X-GitHub-Api-Version: 2026-03-10", f"repos/{REPO}/{path}"]
        if body is not None:
            return subprocess.check_output(command + ["--method", "POST", "--input", "-"],
                                           input=json.dumps(body).encode(), timeout=60)
        if re.fullmatch(r"actions/jobs/[0-9]+/steps/[0-9]+/logs", path):
            # Actions colors its command echo. Capture raw bytes for parsing only.
            command.append("--allow-escape-sequences")
        for attempt in range(3):
            try:
                return subprocess.check_output(command, timeout=60)
            except (subprocess.CalledProcessError, subprocess.TimeoutExpired):
                if attempt == 2:
                    raise
                time.sleep(2 ** attempt)

    def get(self, path):
        return json.loads(self.request(path))

    def dispatch(self, inputs):
        return json.loads(self.request("actions/workflows/rehearse.yml/dispatches",
                                       {"ref": "main", "inputs": inputs}))

    def log(self, job, step):
        return self.request(f"actions/jobs/{job}/steps/{step}/logs").decode("utf-8-sig")


def approval_window(client, run):
    # A rerun has the same run ID and creation time as the original dispatch.
    created = client.get(f"actions/runs/{run}").get("created_at")
    timestamp = r"[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}Z"
    require(isinstance(created, str) and re.fullmatch(timestamp, created),
            "Invalid release creation time")
    started = datetime.strptime(created, "%Y-%m-%dT%H:%M:%SZ").replace(tzinfo=timezone.utc)
    age = datetime.now(timezone.utc) - started
    require(timedelta() <= age < timedelta(hours=24), "Approval expired")


def pages(client, path, key=None):
    result = []
    total = None
    for page in range(1, 101):
        join = "&" if "?" in path else "?"
        response = client.get(f"{path}{join}per_page=100&page={page}")
        if key:
            if total is None:
                total = response["total_count"]
            require(total == response["total_count"], "History changed")
            response = response[key]
        require(isinstance(response, list) and len(response) <= 100, "Incomplete history")
        result.extend(response)
        if len(response) < 100:
            require(total is None or total == len(result), "Missing page")
            return result
    raise ValueError("History exceeds page limit")


def history(client, revision, tag, prior, oid=None, draft=None):
    main = client.get("branches/main")
    require(main["protected"] and main["commit"]["sha"] == revision, "Protected main moved")
    expected = dict(HISTORY)
    for item in prior:
        name = "v" + item.version
        ref = "refs/tags/" + name
        expected[name] = git("rev-parse", ref + "^{commit}"), git("rev-parse", ref)
    if oid:
        expected[tag] = revision, oid
    tags = pages(client, "tags")
    require(len(tags) == len(expected) and {t["name"]: t["commit"]["sha"] for t in tags}
            == {name: pair[0] for name, pair in expected.items()}, "Unexpected tag history")
    for name, (_, obj) in expected.items():
        ref = client.get("git/ref/tags/" + name)["object"]
        require(ref["type"] == "tag" and ref["sha"] == obj, "Tag object changed")
    releases = pages(client, "releases")
    previous = set(expected) - {tag}
    if draft is not None:
        previous.add(tag)
    require(len(releases) == len(previous) and {r["tag_name"] for r in releases} == previous,
            "Unexpected release history or draft")
    current = None
    for release in releases:
        name = release["tag_name"]
        if name == tag:
            current = release
        require(release["draft"] is (name == tag and draft is True)
                and release["prerelease"] is (name == PREVIOUS_TAG), "Wrong release state")
    return current


def evidence(client, revision, identity, mode, digest=None):
    require(re.fullmatch("[1-9][0-9]*/[1-9][0-9]*", identity), "Invalid run")
    run, attempt = map(int, identity.split("/"))
    root = f"actions/runs/{run}"
    path = root + f"/attempts/{attempt}"
    require(client.get(root)["run_attempt"] == attempt, "Run attempt changed")
    info = client.get(path)
    routine = mode == "checks"
    workflow = "checks" if routine else "rehearse"
    require(info["id"] == run and info["run_attempt"] == attempt and
            info["path"] == f".github/workflows/{workflow}.yml" and
            info["event"] == ("push" if routine else "workflow_dispatch") and
            info["head_branch"] == "main" and info["head_sha"] == revision and
            info["conclusion"] == "success" and info["repository"]["full_name"] == REPO
            and info["head_repository"]["full_name"] == REPO, f"Invalid {mode} run")
    jobs = client.get(path + "/jobs")
    require(jobs["total_count"] == len(jobs["jobs"]) == 1, "Expected one job")
    job = jobs["jobs"][0]
    name = {"checks": "check", "unsigned": "Unsigned build", "verify": f"Verify {digest}"}[mode]
    require(job["name"] == name and job["conclusion"] == "success" and
            job["run_id"] == run and job.get("run_attempt", attempt) == attempt, "Wrong job or digest")
    steps = job["steps"]
    if routine:
        require([s["conclusion"] for s in steps if s["name"] == "Run full checks on main"] ==
                ["success"], "Missing full checks")
        return
    active, skipped = (UNSIGNED, VERIFY) if mode == "unsigned" else (VERIFY, UNSIGNED)
    for title, status in ((active, "success"), (skipped, "skipped")):
        require([s["conclusion"] for s in steps if s["name"] == title] == [status],
                "Ambiguous rehearsal steps")
    if mode == "unsigned":
        number = next(s["number"] for s in steps if s["name"] == active)
        lines = client.log(job["id"], number).splitlines()
        markers = [m.groups() for line in lines if (m := re.fullmatch(
            r"(?:[0-9T:.Z-]+ )?TEXTO_UNSIGNED ([a-f0-9]{40}) ([a-f0-9]{64})", line))]
        require(len(markers) == 1 and markers[0][0] == revision, "Missing or ambiguous result")
        return markers[0][1]


def verify_runs(client, data):
    revision = data["commit"]
    evidence(client, revision, data["checks_run"], "checks")
    digest = evidence(client, revision, data["unsigned_run"], "unsigned")
    require(digest == data["unsigned_universal_sha256"], "Unsigned digest mismatch")
    evidence(client, revision, data["verify_run"], "verify", digest)
