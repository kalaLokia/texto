"""Plan release edits in memory. Only apply() writes to the checkout."""
import difflib
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import tempfile

if __package__:
    from .record import parse, require, VERSION
else:
    from record import parse, require, VERSION

GRADLE = Path("app/build.gradle.kts")
ABOUT = Path("app/src/main/res/values/about.xml")
LOG = Path("CHANGELOG.md")
STORE = Path("fastlane/metadata/android")
RECORDS = Path("docs/releases")
PREFIX = "# Changelog\n\n"


def git(*args):
    return subprocess.check_output(["git", *args]).decode().rstrip("\n")


def read(path):
    require(not any(p.is_symlink() for p in [path, *path.parents]), f"Unsafe path {path}")
    return path.read_bytes().decode() if path.exists() else None


def version_key(version):
    return tuple(map(int, version.split(".")))


def progression(records):
    version, code, tree = (1, 0, 0), 5, "Aspen"
    used = {tree.casefold()}
    for record in records:
        current = version_key(record.version)
        require(current > version and record.build > code, "Version and build must increase")
        if version[:2] == current[:2]:
            require(tree == record.codename, "Keep the tree for a patch")
        else:
            require(record.codename.casefold() not in used, "Tree already used")
        version, code, tree = current, record.build, record.codename
        used.add(tree.casefold())


def records():
    require(not RECORDS.is_symlink(), "Unsafe records directory")
    items = [parse(path, read(path)) for path in RECORDS.glob("*")]
    items.sort(key=lambda item: version_key(item.version))
    progression(items)
    return items


def store_path(code):
    return STORE / f"en-US/changelogs/{code}.txt"


def check_tags(items, *, artifact_only=False):
    # Candidate builds may have only one commit. Still honor every visible tag.
    tags = set(git("tag", "--list", "v*").splitlines())
    if not artifact_only:
        require(git("rev-parse", "--is-shallow-repository") == "false",
                "Complete release history required. Fetch full history and published tags.")
        for item in items[:-1]:
            require("v" + item.version in tags,
                    f"Missing tag for v{item.version}. Check published history or reconcile a stale draft.")
    for tag in sorted(tags):
        if tag in ("v0.1.0", "v1.0.0"):
            continue
        require(re.fullmatch("v" + VERSION, tag), f"Unexpected tag {tag}")
        path = RECORDS / f"{tag}.md"
        frozen = subprocess.check_output(["git", "show", f"refs/tags/{tag}:{path}"]).decode()
        require(read(path) == frozen, f"Published record changed or missing: {tag}")
    return tags


def check_generated(items):
    log = read(LOG)
    for item in items:
        require(read(store_path(item.build)) == item.store, f"Stale store entry {item.build}")
        require(log.count(item.changelog) == 1, f"Stale changelog for {item.version}")


def active(version, code, tree, *, artifact_only=False):
    items = records()
    check_tags(items, artifact_only=artifact_only)
    check_generated(items)
    if not items:
        require((version, code, tree) == ("1.0.0", "5", "Aspen"), "Missing release record")
        return
    item = items[-1]
    require((version, code, tree) == (item.version, str(item.build), item.codename),
            "Release record differs from app metadata")
    require(read(LOG).startswith(PREFIX + "".join(r.changelog for r in reversed(items))
                                   + "## Texto Aspen 1.0.0 (build 5) — 30 December 2026\n"),
            "Stale active changelog")


def digest(text):
    return hashlib.sha256(text.encode()).hexdigest() if text is not None else None


def replacements(item, previous, gradle, about, log, store, owned, prior, checking):
    def allowed(value, target, key):
        return (checking or value == target or digest(value) == owned.get(key, "") or
                (prior is not None and value == getattr(prior, key)))

    old_version, old_build, old_tree = previous
    for key, old, new, pattern in (
        ("Code", str(old_build), str(item.build), r"[0-9]+"),
        ("Name", f'"{old_version}"', f'"{item.version}"', rf'"{VERSION}"'),
    ):
        regex = rf"(?m)^( *version{key} = if \(upgradeBaseline\) .* else )({pattern})$"
        matches = re.findall(regex, gradle)
        require(len(matches) == 1 and (checking or matches[0][1] in (old, new)), f"Conflicting version{key}")
        gradle = re.sub(regex, lambda m: m[1] + new, gradle)
    regex = r'(<string name="release_codename" translatable="false">)([^<]+)(</string>)'
    matches = re.findall(regex, about)
    require(len(matches) == 1 and (checking or matches[0][1] in (old_tree, item.codename)), "Conflicting tree")
    about = re.sub(regex, lambda m: m[1] + item.codename + m[3], about)
    require(log.startswith(PREFIX), "Unexpected changelog header")
    anchor = f"## Texto {old_tree} {old_version} (build {old_build}) — "
    require(log.count(anchor) == 1, "Missing or duplicate previous entry")
    boundary = log.index(anchor)
    entry = log[len(PREFIX):boundary]
    require(not entry or allowed(entry, item.changelog, "changelog"), "Conflicting changelog")
    require(store is None or allowed(store, item.store, "store"), "Conflicting Fastlane entry")
    return gradle, about, PREFIX + item.changelog + log[boundary:], item.store


def plan(path, checking=False):
    require(re.fullmatch(rf"docs/releases/v{VERSION}\.md", str(path)), "Invalid record path")
    items = records()
    require(items and str(path) == f"docs/releases/v{items[-1].version}.md", "Expected newest record")
    item = items[-1]
    tags = check_tags(items)
    require("v" + item.version not in tags, "Cannot prepare a tagged version")
    check_generated(items[:-1])
    for file in STORE.glob("*/changelogs/*.txt"):
        if file.stem.isdecimal() and int(file.stem) > item.build:
            raise ValueError(f"Later store build already exists: {file}")
    previous = ("1.0.0", 5, "Aspen")
    if len(items) > 1:
        last = items[-2]
        previous = last.version, last.build, last.codename
    prior = None
    if git("ls-tree", "HEAD", "--", str(path)):
        prior = parse(path, git("show", f"HEAD:{path}"))
        require(prior.build == item.build, "Cannot change committed build")
    state = Path(git("rev-parse", "--absolute-git-dir")) / f"texto-{item.version}-{item.build}.json"
    owned = {} if checking else json.loads(read(state) or "{}")
    paths = [GRADLE, ABOUT, LOG, store_path(item.build)]
    before = [read(p) for p in paths]
    after = replacements(item, previous, *before, owned, prior, checking)
    edits = {p: (a, b) for p, a, b in zip(paths, before, after) if a != b}
    for locale in STORE.glob("*/changelogs"):
        if locale.parent.name != "en-US" and not (locale / f"{item.build}.txt").exists():
            print("Missing translation:", locale.parent.name)
    return item, edits, state


def apply(item, edits, state):
    if not edits:
        return
    receipt = json.dumps(dict(changelog=digest(item.changelog), store=digest(item.store)))
    files = {**edits, state: (read(state), receipt)}
    staged, backups, written = {}, {}, []

    def stage(path, text):
        with tempfile.NamedTemporaryFile(dir=path.parent, delete=False) as tmp:
            tmp.write(text.encode())
            os.fchmod(tmp.fileno(), path.stat().st_mode & 0o777 if path.exists() else 0o644)
            return Path(tmp.name)

    try:
        for path, (old, new) in files.items():
            staged[path] = stage(path, new)
            if old is not None:
                backups[path] = stage(path, old)
        for path, (old, new) in files.items():
            require(read(path) == old, f"Concurrent edit to {path}")
            os.replace(staged[path], path)
            written.append(path)
    except BaseException:
        for path in reversed(written):
            try:
                require(read(path) == files[path][1], "Concurrent edit during recovery")
                if path in backups:
                    os.replace(backups[path], path)
                else:
                    path.unlink()
            except (OSError, ValueError):
                with tempfile.NamedTemporaryFile(dir=state.parent, delete=False, prefix="recover-") as tmp:
                    tmp.write(json.dumps([str(path), files[path]]).encode())
                    print("Manual recovery required:", tmp.name)
        raise
    finally:
        for temp in [*staged.values(), *backups.values()]:
            temp.unlink(missing_ok=True)


def review(path, write):
    item, edits, state = plan(path, checking=not write)
    for target, (old, new) in edits.items():
        print("".join(difflib.unified_diff((old or "").splitlines(True), new.splitlines(True),
                                           str(target) if old is not None else "/dev/null", str(target))))
    print(item.title, item.preview(), sep="\n\n")
    if write:
        apply(item, edits, state)
    else:
        require(not edits, "Stale release files: " + ", ".join(map(str, edits)))
