"""Validate the signed tag and hosted evidence for stable Texto releases."""
import hashlib
import os
from pathlib import Path
import re
import subprocess
import tempfile

REPO = "kalaLokia/texto"
PACKAGE = "xyz.kalalokia.texto"
PREVIOUS_TAG = "v0.1.0"
PREVIOUS_COMMIT = "46f0e68d50fb973f246200082ae468f66ace4162"
STABLE_TAG = "v1.0.0"
CERT = "dfb79d4e99e11855da8e50feb817a4370f980cf3a08689b997c105bb795c51d7"
FIELDS = ("repository", "source_ref", "commit", "channel", "tag", "package",
          "version_name", "version_code", "unsigned_universal_sha256",
          "unsigned_run", "verify_run", "certificate_sha256")


def require(condition, message):
    if not condition:
        raise ValueError(message)


STABLE_COMMIT = "521416d8c885a612d89f9f975709019a35974774"
HISTORY = {PREVIOUS_TAG: (PREVIOUS_COMMIT, "975a0f039cc98f833a7a4dd995f74826f70bac17"),
           STABLE_TAG: (STABLE_COMMIT, "e0b949ac8b6385c6e255a331280eff870b96ca56")}
EXTENSION = ("manifest_format", "tools_commit", "checks_run", "notes_sha256")
SHA = r"[a-f0-9]{40}"


def serialize(data):
    return "".join(f"{key}={data[key]}\n" for key in FIELDS + EXTENSION)


def create(item, revision, tools, checks, unsigned, verify, digest):
    data = dict(repository=REPO, source_ref="refs/heads/main", commit=revision,
                channel="stable", tag="v" + item.version, package=PACKAGE,
                version_name=item.version, version_code=str(item.build),
                unsigned_universal_sha256=digest, unsigned_run=unsigned, verify_run=verify,
                certificate_sha256=CERT, manifest_format="2", tools_commit=tools,
                checks_run=checks, notes_sha256=item.digest)
    require(re.fullmatch(SHA, revision) and re.fullmatch(SHA, tools) and revision != tools,
            "Invalid tools or candidate revision")
    require(re.fullmatch("[a-f0-9]{64}", digest), "Invalid digest")
    runs = (checks, unsigned, verify)
    require(all(re.fullmatch("[1-9][0-9]*/[1-9][0-9]*", value) for value in runs)
            and len({value.split("/")[0] for value in runs}) == 3, "Invalid run identities")
    require(item.build > 5 and tuple(map(int, item.version.split("."))) > (1, 0, 0),
            "Retired release")
    return data


def parse(text, revision, tag, item, tools):
    values = dict(line.partition("=")[::2] for line in text.splitlines())
    expected = create(item, revision, tools, values.get("checks_run", ""),
                      values.get("unsigned_run", ""), values.get("verify_run", ""),
                      values.get("unsigned_universal_sha256", ""))
    require(expected["tag"] == tag and serialize(expected) == text, "Manifest mismatch")
    return expected


def git(*args):
    return subprocess.check_output(["git", "--no-replace-objects", *args]).decode().rstrip("\n")


def blob(revision, path):
    require(re.fullmatch(SHA, revision), "Invalid revision")
    entry = git("ls-tree", revision, "--", str(path))
    require(entry.startswith("100644 blob ") and entry.endswith("\t" + str(path)),
            f"Missing regular file {path}")
    return subprocess.check_output(["git", "--no-replace-objects", "cat-file", "blob",
                                    entry.split()[2]]).decode()


def candidate(revision, tag):
    from record import VERSION, parse as read_record
    from prepare import GRADLE, ABOUT, LOG, store_path, replacements, progression
    require(re.fullmatch(SHA, revision) and re.fullmatch("v" + VERSION, tag), "Invalid target")
    paths = git("ls-tree", "-r", "--name-only", revision, "--", "docs/releases").splitlines()
    items = [read_record(path, blob(revision, path)) for path in paths]
    items.sort(key=lambda r: tuple(map(int, r.version.split("."))))
    progression(items)
    require(items and "v" + items[-1].version == tag, "Wrong active record")
    item = items[-1]
    previous = ("1.0.0", 5, "Aspen")
    if len(items) > 1:
        old = items[-2]
        previous = old.version, old.build, old.codename
    files = tuple(blob(revision, path) for path in (GRADLE, ABOUT, LOG, store_path(item.build)))
    require(replacements(item, previous, *files, {}, None, True) == files, "Stale metadata")
    require(files[2].startswith("# Changelog\n\n" + "".join(r.changelog for r in reversed(items))
                                + "## Texto Aspen 1.0.0 (build 5) — 30 December 2026\n"),
            "Changed changelog history")
    for old in items[:-1]:
        require(blob(revision, store_path(old.build)) == old.store, "Changed store history")
    return item, items[:-1]


def verify_signature(kind, oid, public_key, fingerprint):
    require(kind in ("tag", "commit") and re.fullmatch("[A-F0-9]{40}", fingerprint)
            and re.fullmatch(SHA, oid), "Invalid signer or object")
    with tempfile.TemporaryDirectory() as home:
        env = dict(os.environ, GNUPGHOME=home)
        subprocess.run(["gpg", "--batch", "--import"], input=public_key, env=env, check=True)
        result = subprocess.run(["git", "--no-replace-objects", "-c", "gpg.program=gpg", "verify-" + kind, "--raw", oid],
                                env=env, stderr=subprocess.PIPE, text=True, check=True)
        signers = re.findall(r"^\[GNUPG:\] VALIDSIG ([A-F0-9]+) ", result.stderr, re.M)
        require(signers == [fingerprint], "Untrusted signing fingerprint")


def verified_tag(tag, revision, public_key, fingerprint, tools, *, historical=False):
    from record import VERSION
    require(re.fullmatch("v" + VERSION, tag) and tag not in HISTORY, "Invalid production tag")
    oid = git("rev-parse", "--verify", "refs/tags/" + tag)
    verify_signature("tag", oid, public_key, fingerprint)
    raw = git("cat-file", "tag", oid)
    header, body = raw.split("\n\n", 1)
    require(header.splitlines()[:3] == [f"object {revision}", "type commit", f"tag {tag}"],
            "Unexpected tag header")
    message, signature, _ = body.partition("-----BEGIN PGP SIGNATURE-----")
    require(signature, "Missing signed manifest")
    if historical:
        # Earlier releases may have used another tools pin. Read it only after authentication.
        tools = next((line.partition("=")[2] for line in message.splitlines()
                      if line.startswith("tools_commit=")), "")
    item, prior = candidate(revision, tag)
    return parse(message, revision, tag, item, tools), item, prior, oid


def validate_apk(data, path, check_apk):
    digest = hashlib.sha256(Path(path).read_bytes()).hexdigest()
    require(digest == data["unsigned_universal_sha256"], "Unreviewed APK bytes")
    actual = check_apk(Path(path), "universal", data["commit"])
    require(actual == (data["version_code"], data["version_name"]), "Unexpected APK version")
