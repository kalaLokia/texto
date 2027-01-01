"""Only local fixtures. No environment credentials or live GitHub calls."""
from dataclasses import replace
from datetime import datetime, timezone
import subprocess
import textwrap
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

from coordinator import coordinate
from hosted import approval_window, URL, UNSIGNED, VERIFY, history, pages, verify_runs
from manifest import HISTORY, REPO, create, parse, serialize, validate_apk
from record import parse as record
from test_record import HEADER, PATH, FIX

SHA, PIN, DIGEST = "a"*40, "b"*40, "c"*64
ITEM = record(PATH, HEADER + FIX)
TAG = "v" + ITEM.version


class Fake:
    def __init__(self, sha=SHA, digest=DIGEST):
        self.sha, self.digest = sha, digest
        self.tags = dict(HISTORY)
        self.sent = []
        self.releases = [dict(tag_name=t, draft=False, prerelease=t == "v0.1.0") for t in HISTORY]
        self.event = "push"
        self.results = 1
        self.attempt = 1
        self.job_digest = digest

    def dispatch(self, inputs):
        self.sent.append(inputs)
        run = 101 if inputs["mode"] == "unsigned" else 102
        return {"workflow_run_id": run, "html_url": URL + str(run)}

    def log(self, job, number):
        assert (job, number) == (1101, 7)
        return f"TEXTO_UNSIGNED {self.sha} {self.digest}\n" * self.results

    def get(self, path):
        if path == "branches/main":
            return dict(protected=True, commit=dict(sha=self.sha))
        if path.startswith("tags?"):
            return [dict(name=k, commit=dict(sha=v[0])) for k, v in self.tags.items()]
        if path.startswith("git/ref/tags/"):
            return dict(object=dict(type="tag", sha=self.tags[path.split("/")[-1]][1]))
        if path.startswith("releases?"):
            return self.releases
        if path.startswith("actions/workflows/"):
            return dict(total_count=1, workflow_runs=[dict(id=100, run_attempt=1)])
        run = int(path.split("/")[2])
        routine = run == 100
        if path.endswith("/jobs"):
            steps = [dict(name="Run full checks on main", conclusion="success")] if routine else [
                dict(name=name, number=n, conclusion="success" if run == active else "skipped")
                for name, n, active in [(UNSIGNED, 7, 101), (VERIFY, 8, 102)]]
            name = {100: "check", 101: "Unsigned build", 102: "Verify " + self.job_digest}[run]
            return dict(total_count=1, jobs=[dict(id=run+1000, run_id=run, run_attempt=1,
                                                 conclusion="success", name=name, steps=steps)])
        return dict(id=run, run_attempt=self.attempt, head_sha=self.sha, head_branch="main",
                    conclusion="success", event=self.event if routine else "workflow_dispatch",
                    repository=dict(full_name=REPO), head_repository=dict(full_name=REPO),
                    path=".github/workflows/" + ("checks" if routine else "rehearse") + ".yml")


class Gate(unittest.TestCase):
    def test_manifest(self):
        for item in (ITEM, replace(ITEM, version="1.1.0", build=7, codename="Elm")):
            data = create(item, SHA, PIN, "100/1", "101/1", "102/1", DIGEST)
            text = serialize(data)
            tag = "v" + item.version
            self.assertEqual(parse(text, SHA, tag, item, PIN), data)
            for old, new in [(PIN, SHA), (SHA, PIN), ("stable", "beta"), ("102/1", "101/2"),
                             (item.digest, "0"*64), ("manifest_format=2", ""), ("\n", "\r\n")]:
                with self.assertRaises(ValueError):
                    parse(text.replace(old, new), SHA, tag, item, PIN)
            with self.assertRaises(ValueError):
                validate_apk(data, __file__, self.fail)

    def test_evidence(self):
        data = create(ITEM, SHA, PIN, "100/1", "101/1", "102/1", DIGEST)
        verify_runs(Fake(), data)
        for key, value in [("event", "pull_request"), ("results", 2), ("results", 0),
                           ("attempt", 2), ("digest", "f"*64), ("job_digest", "f"*64), ("sha", PIN)]:
            fake = Fake()
            setattr(fake, key, value)
            with self.assertRaises(ValueError):
                verify_runs(fake, data)

    def test_history(self):
        fake = Fake()
        history(fake, SHA, TAG, [])
        with self.assertRaises(ValueError):
            history(fake, SHA, TAG, [], PIN)
        fake.tags[TAG] = SHA, PIN
        history(fake, SHA, TAG, [], PIN)
        with self.assertRaises(ValueError):
            history(fake, SHA, TAG, [])
        with patch.object(fake, "get", side_effect=[list(range(100)), [100]]):
            self.assertEqual(len(pages(fake, "tags")), 101)

    def test_preserve_unowned_manifest(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            manifest = root / "manifest.txt"
            manifest.write_text("unrelated")
            for state in (None, "{}", "invalid"):
                if state is not None:
                    (root / "state.json").write_text(state)
                for revision in (None, SHA):
                    with self.assertRaises(ValueError):
                        coordinate(root, Fake(), revision)
                    self.assertEqual(manifest.read_text(), "unrelated")

    def test_recovery(self):
        with tempfile.TemporaryDirectory() as tmp, patch("coordinator.trust", return_value=(PIN, b"", "")), \
                patch("coordinator.prior_history"), patch("coordinator.git", return_value=PATH), \
                patch("coordinator.candidate", return_value=(ITEM, [])):
            client = Fake()
            root = Path(tmp)
            with patch.object(client, "dispatch", side_effect=TimeoutError), self.assertRaises(TimeoutError):
                coordinate(root, client, SHA, ask=lambda _: TAG)
            with self.assertRaisesRegex(ValueError, "Uncertain"):
                coordinate(root, client)
            with self.assertRaisesRegex(ValueError, "confirmed"):
                coordinate(root, client, reconcile="101", ask=lambda _: "101")
            coordinate(root, client, ask=lambda _: DIGEST)
            self.assertEqual(len(client.sent), 1)
            self.assertTrue((root / "manifest.txt").exists())
            client.sha = PIN
            with self.assertRaises(ValueError):
                coordinate(root, client)
            self.assertFalse((root / "manifest.txt").exists())

    def test_manual_and_cancelled(self):
        with tempfile.TemporaryDirectory() as tmp, patch("coordinator.trust", return_value=(PIN, b"", "")), \
                patch("coordinator.prior_history"), patch("coordinator.git", return_value=PATH), \
                patch("coordinator.candidate", return_value=(ITEM, [])):
            root = Path(tmp)
            fake = Fake()
            with self.assertRaisesRegex(ValueError, "cancelled"):
                coordinate(root, fake, SHA, ask=lambda _: "")
            coordinate(root, fake, SHA, manual=["101/1", "102/1"],
                       ask=lambda prompt: TAG if "inventory" in prompt else DIGEST)
            self.assertFalse(fake.sent)
            manifest = root / "manifest.txt"
            self.assertTrue(manifest.is_file())
            manifest.write_text("manual replacement")
            with self.assertRaisesRegex(ValueError, "Unrecognized manifest"):
                coordinate(root, fake)
            self.assertEqual(manifest.read_text(), "manual replacement")

    def test_escape_sequences_only_for_captured_step_logs(self):
        from hosted import GitHub
        client = GitHub()
        flag = "--allow-escape-sequences"
        log = f"\x1b[36;1mcommand\x1b[0m\nTEXTO_UNSIGNED {SHA} {DIGEST}\n"
        with patch("subprocess.check_output", return_value=log.encode()) as run:
            self.assertEqual(client.log(123, 5), log)
            self.assertIn(flag, run.call_args.args[0])
            run.return_value = b"{}"
            client.get("actions/runs/123")
            self.assertNotIn(flag, run.call_args.args[0])
            client.dispatch({"mode": "unsigned"})
            self.assertNotIn(flag, run.call_args.args[0])

    def test_transient_reads_only(self):
        from hosted import GitHub
        with patch("hosted.time.sleep"), patch("hosted.subprocess.check_output",
                side_effect=[subprocess.TimeoutExpired("gh", 1), b"{}"]) as call:
            self.assertEqual(GitHub().get("branches/main"), {})
            self.assertEqual(call.call_count, 2)
        with patch("hosted.subprocess.check_output", side_effect=TimeoutError) as call:
            with self.assertRaises(TimeoutError):
                GitHub().dispatch({"mode": "unsigned"})
            self.assertEqual(call.call_count, 1)

    def test_approval_window(self):
        client = Fake()
        now = datetime(2030, 1, 2, tzinfo=timezone.utc)
        with patch("hosted.datetime", wraps=datetime) as clock, patch.object(client, "get") as get:
            clock.now.return_value = now
            get.return_value = dict(created_at="2030-01-01T00:00:01Z", run_attempt=2)
            approval_window(client, "123")
            get.assert_called_once_with("actions/runs/123")
            for created in ("2030-01-01T00:00:00Z", "2029-12-31T23:59:59Z",
                            "2030-01-02T00:00:01Z", "invalid", "", None):
                get.return_value = dict(created_at=created, run_attempt=2,
                                        run_started_at="2030-01-01T23:59:59Z")
                with self.assertRaises(ValueError):
                    approval_window(client, "123")

    def test_workflow_contract(self):
        workflows = Path(".github/workflows")
        rehearsal = (workflows / "rehearse.yml").read_text()
        for step in (UNSIGNED, VERIFY):
            self.assertEqual(rehearsal.count("- name: " + step), 1)
        self.assertEqual(rehearsal.count("TEXTO_UNSIGNED "), 1)
        self.assertIn("Run full checks on main", (workflows / "checks.yml").read_text())
        production = (workflows / "release.yml").read_text()
        self.assertEqual(production.count("contents: write"), 1)
        self.assertIn("contents: write", production.split("\n  publish:\n")[1])
        self.assertIn("vars.RELEASE_APPROVED_TAG", production)
        self.assertEqual(production.count("ref: ${{ vars.RELEASE_TOOLS_SHA }}"), 3)
        self.assertNotIn("secrets.", production.split("\n  sign:\n")[0])
        self.assertIn('approval_window(GitHub(), os.environ["GITHUB_RUN_ID"])', production)
        self.assertNotIn("ASPEN_", production)
        self.assertNotIn("aspen-beta-", production)
        self.assertEqual(production.count("vars.RELEASE_ENABLED"), 2)
        self.assertEqual(production.count("vars.RELEASE_REVIEWED_SHA"), 2)
        self.assertIn("environment: release-sign", production.split("\n  sign:\n")[1].split("\n  publish:")[0])
        self.assertIn("environment: release-publish", production.split("\n  publish:\n")[1])
        self.assertIn("*approval-window", production)

    def test_activation(self):
        workflow = Path(".github/workflows/release.yml").read_text()
        manifest = workflow.split("      - uses:", 1)[0]
        blocks = [part.split("\n      - ", 1)[0] for part in manifest.split("        run: |\n")[1:]]
        self.assertEqual(len(blocks), 2)
        script = "\n".join(map(textwrap.dedent, blocks))
        valid = dict(ENABLED="true", APPROVED_TAG=TAG, APPROVED_SHA=SHA, RELEASE_TOOLS_SHA=PIN,
                     GITHUB_SHA=SHA, GITHUB_REF="refs/tags/" + TAG)
        for change in ({}, {"ENABLED": "TRUE"}, {"ENABLED": "false"},
                       {"ENABLED": "", "ASPEN_RELEASE_ENABLED": "true"},
                       {"APPROVED_SHA": "", "ASPEN_REVIEWED_SHA": SHA},
                       {"APPROVED_SHA": PIN}, {"GITHUB_REF": "refs/heads/main"},
                       {"APPROVED_TAG": TAG + "-beta", "GITHUB_REF": "refs/tags/" + TAG + "-beta"},
                       {"RELEASE_TOOLS_SHA": SHA}, {"RELEASE_TOOLS_SHA": "short"}):
            with self.subTest(change=change):
                result = subprocess.run(["bash", "-c", script], env={**valid, **change})
                self.assertEqual(result.returncode == 0, not change)
