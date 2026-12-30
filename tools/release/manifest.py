"""Validate the signed tag and hosted evidence for Texto's first stable release."""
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
TAG = "v1.0.0"
CODE = "5"
CERT = "dfb79d4e99e11855da8e50feb817a4370f980cf3a08689b997c105bb795c51d7"
FIELDS = ("repository", "source_ref", "commit", "channel", "tag", "package",
          "version_name", "version_code", "unsigned_universal_sha256",
          "unsigned_run", "verify_run", "certificate_sha256")


def require(condition, message):
    if not condition:
        raise ValueError(message)


def parse(text, revision, tag):
    lines = text.splitlines()
    require(len(lines) == len(FIELDS), "Unexpected manifest length")
    data = {}
    for key, line in zip(FIELDS, lines):
        name, _, value = line.partition("=")
        require(name == key and value, f"Missing or misplaced {key}")
        data[key] = value
    require(re.fullmatch("[a-f0-9]{40}", revision) and tag == TAG, "Unexpected target")
    expected = dict(repository=REPO, source_ref="refs/heads/main", commit=revision,
                    channel="stable", tag=TAG, package=PACKAGE, version_name=TAG[1:],
                    version_code=CODE, certificate_sha256=CERT)
    for key, value in expected.items():
        require(data[key] == value, f"Wrong {key}")
    require(re.fullmatch("[a-f0-9]{64}", data["unsigned_universal_sha256"]), "Invalid digest")
    for key in ("unsigned_run", "verify_run"):
        require(re.fullmatch("[1-9][0-9]*/[1-9][0-9]*", data[key]), f"Invalid {key}")
    require(data["unsigned_run"].split("/")[0] != data["verify_run"].split("/")[0],
            "Two distinct workflow dispatches required")
    return data


def verified_tag(tag, revision, public_key, fingerprint):
    """Use only the independently configured public key, never the user's keyring."""
    require(tag == TAG and re.fullmatch("[A-F0-9]{40}", fingerprint), "Invalid tag or signer")
    ref = "refs/tags/" + tag
    oid = subprocess.check_output(["git", "rev-parse", "--verify", ref], text=True).strip()
    with tempfile.TemporaryDirectory() as home:
        env = dict(os.environ, GNUPGHOME=home)
        subprocess.run(["gpg", "--batch", "--import"], input=public_key, env=env, check=True)
        result = subprocess.run(["git", "-c", "gpg.program=gpg", "verify-tag", "--raw", oid],
                                env=env, stderr=subprocess.PIPE, text=True, check=True)
        signers = re.findall(r"^\[GNUPG:\] VALIDSIG ([A-F0-9]+) ", result.stderr, re.M)
        require(signers == [fingerprint], "Untrusted signing fingerprint")
    raw = subprocess.check_output(["git", "cat-file", "tag", oid], text=True)
    header, body = raw.split("\n\n", 1)
    require(header.splitlines()[:3] == [f"object {revision}", "type commit", f"tag {tag}"],
            "Unexpected tag header")
    message, signature, _ = body.partition("-----BEGIN PGP SIGNATURE-----")
    require(signature, "Missing signed manifest")
    return parse(message, revision, tag)


def validate_apk(data, path, check_apk):
    digest = hashlib.sha256(Path(path).read_bytes()).hexdigest()
    require(digest == data["unsigned_universal_sha256"], "Unreviewed APK bytes")
    actual = check_apk(Path(path), "universal", data["commit"])
    require(actual == (data["version_code"], data["version_name"]), "Unexpected APK version")
