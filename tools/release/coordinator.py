"""Private, resumable rehearsal. Never dispatch production."""
import fcntl
import hashlib
import json
import os
from pathlib import Path
import re
import tempfile

from hosted import URL, evidence, history, pages, verify_runs
from manifest import candidate, create, git, require, serialize
from prepare import version_key
from release_gate import prior_history, trust


def save(path, text):
    with tempfile.NamedTemporaryFile(dir=path.parent, delete=False) as stream:
        stream.write(text.encode())
        stream.flush()
        os.fsync(stream.fileno())
    os.replace(stream.name, path)


def coordinate(directory, client, revision=None, reconcile=None, ask=input, manual=None):
    root = Path(directory).resolve()
    require(not any((p / ".git").exists() for p in [root, *root.parents]), "State inside Git")
    if revision is not None:
        root.mkdir(mode=0o700, exist_ok=True)
    require(root.stat().st_uid == os.getuid() and root.stat().st_mode & 0o077 == 0,
            "State directory must be private")
    lock = os.open(root, os.O_RDONLY | os.O_DIRECTORY)
    try:
        fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
        manifest = root / "manifest.txt"
        state = root / "state.json"
        if revision is not None:
            require(not any(root.iterdir()), "Use resume or an empty state directory")
            progress = {"format": "texto-rehearsal-1", "revision": revision}
            if manual:
                for mode, identity in zip(("unsigned", "verify"), manual, strict=True):
                    require(re.fullmatch("[1-9][0-9]*/[1-9][0-9]*", identity), "Expected ID/attempt")
                    progress[mode] = identity
                    progress[mode + "_url"] = URL + identity.split("/")[0]
                progress["manual"] = True
        else:
            require(state.is_file() and not state.is_symlink(), "Missing rehearsal state")
            progress = json.loads(state.read_text())
            require(isinstance(progress, dict) and progress.get("format") == "texto-rehearsal-1"
                    and all(re.fullmatch("[a-f0-9]{40}", progress.get(k, "")) for k in ("revision", "tools"))
                    and re.fullmatch("[1-9][0-9]*/[1-9][0-9]*", progress.get("checks", "")),
                    "Invalid rehearsal state")
            require(not manifest.is_symlink(), "Unsafe manifest path")
            if manifest.exists():
                require(manifest.is_file() and hashlib.sha256(manifest.read_bytes()).hexdigest()
                        == progress.get("manifest_sha256"), "Unrecognized manifest")
                manifest.unlink()
        advance(state, progress, manifest, client, reconcile, ask)
    finally:
        os.close(lock)


def advance(state, progress, manifest, client, reconcile, ask):
    revision = progress["revision"]
    tools, key, signer = trust(revision)
    require(progress.setdefault("tools", tools) == tools, "Tools pin changed")
    names = git("ls-tree", "--name-only", "-r", revision, "--", "docs/releases").splitlines()
    require(names, "No release record")
    tag = max((Path(n).stem for n in names), key=lambda n: version_key(n[1:]))
    item, prior = candidate(revision, tag)
    prior_history(revision, prior, key, signer)

    def checkpoint():
        save(state, json.dumps(progress, sort_keys=True))

    def validate():
        history(client, revision, tag, prior)
        evidence(client, revision, progress["checks"], "checks")

    if "checks" not in progress:
        runs = pages(client, f"actions/workflows/checks.yml/runs?branch=main&event=push&head_sha={revision}",
                     "workflow_runs")
        require(len(runs) == 1, "Expected one main push checks run")
        progress["checks"] = f"{runs[0]['id']}/{runs[0]['run_attempt']}"
    validate()
    if reconcile:
        require(progress.get("pending") and re.fullmatch("[1-9][0-9]*", reconcile),
                "No uncertain dispatch or invalid ID")
        mode = progress["pending"]
        evidence(client, revision, reconcile + "/1", mode, progress.get("digest"))
        require(ask(f"Confirm recovered {mode} run {URL}{reconcile} by entering its ID: ") == reconcile,
                "Recovery cancelled")
        progress[mode] = reconcile + "/1"
        progress[mode + "_url"] = URL + reconcile
        del progress["pending"]
        checkpoint()
    require("pending" not in progress, "Uncertain dispatch. Reconcile the exact run ID")
    print(item.title, item.build, revision, item.preview(), sep="\n")
    for mode in ("unsigned", "verify"):
        if mode not in progress:
            inputs = {"mode": mode, "revision": revision}
            if mode == "unsigned":
                require(ask("Confirm unused build against private inventory and dispatch by typing the tag: ")
                        == tag, "Dispatch cancelled")
            else:
                require(ask("Enter the checksum from the unsigned summary to dispatch verification: ")
                        == progress["digest"], "Checksum not confirmed")
                inputs["digest"] = progress["digest"]
                require(evidence(client, revision, progress["unsigned"], "unsigned") == inputs["digest"],
                        "Unsigned run changed")
            validate()
            progress["pending"] = mode
            checkpoint()
            response = client.dispatch(inputs)
            run = str(response["workflow_run_id"])
            require(re.fullmatch("[1-9][0-9]*", run) and response["html_url"] == URL + run,
                    "Invalid dispatch response")
            progress[mode] = run + "/1"
            progress[mode + "_url"] = URL + run
            del progress["pending"]
            checkpoint()
        print(progress[mode + "_url"])
        if client.get("actions/runs/" + progress[mode].split("/")[0]).get("status", "completed") != "completed":
            print("Run pending. Use resume after completion.")
            return
        digest = evidence(client, revision, progress[mode], mode, progress.get("digest"))
        if mode == "unsigned":
            require(progress.setdefault("digest", digest) == digest, "Unsigned checksum changed")
            print("Unsigned SHA-256", digest)
            checkpoint()
    if progress.get("manual"):
        require(ask("Confirm inventory and type the tag: ") == tag and
                ask("Enter the checksum from the unsigned summary: ") == progress["digest"],
                "Manual evidence not confirmed")
    data = create(item, revision, tools, progress["checks"], progress["unsigned"],
                  progress["verify"], progress["digest"])
    verify_runs(client, data)
    validate()
    text = serialize(data)
    progress["manifest_sha256"] = hashlib.sha256(text.encode()).hexdigest()
    checkpoint()
    save(manifest, text)
    print("Review unsigned manifest", manifest)
