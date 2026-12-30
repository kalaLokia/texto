"""Routine checks. Run from the repository root."""
import argparse
import os
from pathlib import Path
import re
import subprocess
import tempfile
from urllib.parse import unquote, urlsplit
import xml.etree.ElementTree as ET

ALL = {"rust", "android", "release"}
LOAD = "io::tests::test_100mb_file_load_performance"


def select(paths):
    selected = set()
    for path in paths:
        if path.startswith((".github/workflows/", ".github/actions/", "tools/check", "tools/test_check")):
            return ALL
        if path.startswith("core-rs/") or "jni" in path.lower() or path.endswith("/NativeLib.kt"):
            selected.update(("rust", "android"))
        elif path.startswith(("app/", "gradle/", "gradlew")) or path.endswith(".gradle.kts"):
            selected.add("android")
        elif path.startswith(("tools/release/", "tools/rehearse-release.py",
                              "tools/sign-apks.py", "tools/compare-releases.py")):
            selected.add("release")
        elif not (path.endswith(".md") or path.startswith(("docs/", "fastlane/"))):
            return ALL
    return selected


def changed(base):
    if not base:
        return ALL
    try:
        names = subprocess.check_output(
            ["git", "diff", "--no-renames", "--name-only", "-z", base, "--"], stderr=subprocess.PIPE)
        new = subprocess.check_output(["git", "ls-files", "--others", "--exclude-standard", "-z"])
    except subprocess.CalledProcessError:
        return ALL
    return select(os.fsdecode(names + new).split("\0")[:-1])


def require(condition, message):
    if not condition:
        raise ValueError(message)


def prose(source):
    return re.sub(r"^```.*?^```[^\n]*", "", source, flags=re.M | re.S)


def anchors(source):
    result = set(re.findall(r"""<a\s+(?:name|id)=["']([^"']+)["']""", prose(source)))
    for title in re.findall(r"^#{1,6}[ \t]+(.+)$", prose(source), re.M):
        slug = re.sub(r"[^\w -]", "", title.strip().lower()).replace(" ", "-")
        name = slug
        index = 0
        while name in result:
            index += 1
            name = f"{slug}-{index}"
        result.add(name)
    return result


def links(file):
    content = prose(file.read_text())
    refs = re.findall(r'\]\(([^)]+)\)|(?:href|src)=["\']([^"\']+)["\']', content)
    for markdown, html in refs:
        url = urlsplit(markdown or html)
        if url.scheme or url.netloc:
            continue
        target = file.parent / unquote(url.path) if url.path else file
        error = f"{file}: broken link {url.geturl()}"
        require(target.exists(), error)
        if url.fragment and target.suffix == ".md":
            require(unquote(url.fragment) in anchors(target.read_text()), error)


def metadata():
    gradle = Path("app/build.gradle.kts").read_text()
    def production(key):
        match = re.search(rf"^\s*version{key} = (?:if \(upgradeBaseline\) .* else )?([^\s]+)$",
                          gradle, re.M)
        require(match, f"Cannot read production version{key}")
        return match.group(1).strip('"')

    code, version = production("Code"), production("Name")
    tree = ET.parse("app/src/main/res/values/about.xml").findtext("string[@name='release_codename']")
    heading = re.search(r"^## (.*)", Path("CHANGELOG.md").read_text(), re.M).group(1)
    require(heading.split(" — ")[0] == f"Texto {tree} {version} (build {code})",
            f"Production metadata differs from {heading}")
    root = Path("fastlane/metadata/android")
    require((root / f"en-US/changelogs/{code}.txt").is_file(), "Missing Fastlane entry")
    for file in root.glob("*/changelogs/*.txt"):
        fastlane(file.read_bytes().decode(), file)


def fastlane(body, file="Fastlane"):
    require(body.strip() and len(body) <= 500, f"{file}: {len(body)} characters")


def notes(body):
    require(not re.search(r"(?m)^ {0,3}#(?:\s|$)|^=+\s*$|<[^>]+>|\{\{|\$\{|\b(?:TODO|TBD)\b", body),
            "Remove title or template markers")
    parts = re.split(r"(?m)^ {0,3}#{2,6}(?=[ \t]|$)(.*)$", body)
    require(body.strip(), "Empty body")
    for heading, section in zip(parts[1::2], parts[2::2]):
        require(heading.strip(" #\t") and section.strip(), "Empty heading or section")


def run(*args):
    print("+", *args, flush=True)
    subprocess.run(args, check=True)


def isolated(command, **kwargs):
    result = subprocess.run(command, text=True, stdout=subprocess.PIPE, **kwargs)
    print(result.stdout, flush=True)
    result.check_returncode()
    require("test result: ok. 1 passed;" in result.stdout, "Expected exactly one load test")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--base")
    parser.add_argument("--body", type=Path)
    args = parser.parse_args()
    jobs = changed(args.base)
    print("Checking documentation, metadata, fixtures and", sorted(jobs), flush=True)
    for file in subprocess.check_output(["git", "ls-files", "-co", "--exclude-standard",
                                         "-z", "*.md"], text=True).split("\0")[:-1]:
        if Path(file).exists():
            links(Path(file))
    metadata()
    if args.body:
        notes(args.body.read_text())
    run("python3", "-B", "tools/test_check.py")
    manifest = ["--manifest-path", "core-rs/Cargo.toml"]
    if "rust" in jobs:
        run("cargo", "fmt", *manifest, "--", "--check")
        test = ["cargo", "test", "--locked", *manifest]
        run(*test, "--", "--skip", LOAD)
        with tempfile.TemporaryDirectory() as temp:
            env = dict(os.environ, TMPDIR=temp, TMP=temp, TEMP=temp)
            for profile in ("test", "release"):
                isolated(test + ["--profile", profile, "--lib", "--", "--exact", LOAD,
                                 "--nocapture"], env=env)
        run("cargo", "clippy", "--locked", *manifest, "--all-targets", "--", "-D", "warnings")
    if jobs & {"android", "release"}:
        run("java", "-version")
        run("cargo", "ndk", "--version")
        run("cargo", "fetch", "--locked", *manifest, "--target", "aarch64-linux-android",
            "--target", "x86_64-linux-android")
    if "android" in jobs:
        run("./gradlew", "testDebugUnitTest", "lintDebug", "assembleDebug",
            "assembleDebugAndroidTest", ":app:verifyNotices")
    if "release" in jobs:
        run("./gradlew", ":app:assembleRelease")
        run("python3", "-B", "-m", "unittest", "discover", "-s", "tools/release", "-v")


if __name__ == "__main__":
    main()
