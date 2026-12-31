"""Strict, data-only stable release records and deterministic destination text."""
from dataclasses import dataclass
from datetime import date
from hashlib import sha256
import re

if __package__:
    from .manifest import CERT, REPO, require
else:
    from manifest import CERT, REPO, require


def fastlane(body, file="Fastlane"):
    require(body.strip() and len(body) <= 500, f"{file}: {len(body)} characters")


def notes(body):
    require(not re.search(r"(?m)^ {0,3}#(?:\s|$)|^=+\s*$|<[^>]+>|\{\{|\$\{|\b(?:TODO|TBD)\b", body),
            "Remove title or template markers")
    parts = re.split(r"(?m)^ {0,3}#{2,6}(?=[ \t]|$)(.*)$", body)
    require(body.strip(), "Empty body")
    for heading, section in zip(parts[1::2], parts[2::2]):
        require(heading.strip(" #\t") and section.strip(), "Empty heading or section")


NUMBER = r"(?:0|[1-9][0-9]*)"
VERSION = rf"{NUMBER}\.{NUMBER}\.{NUMBER}"
FIELDS = {"format", "version", "build", "codename", "channel", "date"}
OVERRIDES = {"GitHub override", "Changelog override", "Fastlane override"}
SHARED = {"Before updating", "Known issues"}
MONTHS = "January February March April May June July August September October November December".split()


@dataclass(frozen=True)
class Release:
    version: str
    build: int
    codename: str
    released: date
    body: str
    changelog: str
    store: str

    @property
    def title(self):
        return f"Texto {self.codename} {self.version}"

    @property
    def digest(self):
        return sha256(f"{self.title}\n\n{self.body}\n".encode()).hexdigest()

    def preview(self, revision=None, run=None):
        if revision is None and run is None:
            links = "Source (pending) · Build (pending)"
        else:
            require(re.fullmatch("[a-f0-9]{40}", revision or "") and
                    re.fullmatch("[1-9][0-9]*", str(run)), "Invalid footer evidence")
            base = f"https://github.com/{REPO}"
            links = f"[Source]({base}/tree/{revision}) · [Build]({base}/actions/runs/{run})"
        return f"{self.body}\n\nCertificate SHA-256 `{CERT}`\n\n{links}\n"


def groups(text, level, reserved=False):
    parts = re.split(rf"(?m)^{level} (.+)$", text)
    result = {}
    if parts[0].strip():
        result[""] = parts[0].strip()
    for key, content in zip(parts[1::2], parts[2::2]):
        require(key == key.strip() and key and key not in result and content.strip(),
                f"Duplicate or empty section {key}")
        require(reserved or key not in SHARED | OVERRIDES, f"Nested section {key}")
        require(not key.lower().endswith(" override") or key in OVERRIDES, "Unknown override")
        result[key] = content.strip()
    return result


def changes(sections, level):
    require(sections and ("" not in sections or len(sections) == 1), "Ambiguous or missing changes")
    output = []
    for heading, content in sections.items():
        lines = content.splitlines()
        if heading or len(lines) > 1:
            require(all(re.fullmatch(r"- \S.*", line) for line in lines), "Use one bullet per change")
        output.append(f"{level} {heading}\n{content}" if heading else content)
    return "\n\n".join(output)


def parse(path, source):
    require("\r" not in source and source.startswith("---\n"), "Expected LF record header")
    header, end, text = source[4:].partition("\n---\n")
    require(end, "Unclosed record header")
    fields = {}
    for line in header.splitlines():
        key, sep, value = line.partition(": ")
        require(sep and key in FIELDS and key not in fields and value.strip() == value,
                f"Invalid field {key}")
        fields[key] = value
    require(fields.keys() == FIELDS and fields["format"] == "1" and fields["channel"] == "stable",
            "Expected all format 1 stable fields")
    version, tree, code = fields["version"], fields["codename"], fields["build"]
    require(re.fullmatch(VERSION, version) and str(path) == f"docs/releases/v{version}.md",
            "Invalid version or record path")
    require(re.fullmatch(r"[A-Z][a-zA-Z]*(?: [A-Z][a-zA-Z]*)*", tree), "Invalid tree")
    require(re.fullmatch("[1-9][0-9]{0,9}", code) and int(code) <= 2100000000, "Invalid build")
    day = date.fromisoformat(fields["date"])
    require(day.isoformat() == fields["date"], "Expected YYYY-MM-DD")
    title = f"Texto {tree} {version}"
    require(title.casefold() not in text.casefold() and not re.search(
        r"Certificate SHA-256|\[(Source|Build)\]|^[ \t]+#|^#(?!##? )", text, re.M | re.I),
        "Reserved title, footer or heading")
    require(not re.search(r"<[^>]+>|\{\{|\$\{|\b(?:TODO|TBD)\b|^=+\s*$", text, re.M),
            "Remove template markers")
    sections = groups(text, "##", True)
    overrides = {key: sections.pop(key) for key in OVERRIDES if key in sections}
    warnings = {key: sections.pop(key) for key in SHARED if key in sections}
    require(all(not re.search("^#", part, re.M) for part in [*sections.values(), *warnings.values()]),
            "Subheadings only allowed in overrides")
    changes(sections, "##")

    def render(destination, level):
        selected = sections
        if destination in overrides:
            selected = groups(overrides[destination], "###")
        parts = []
        if "Before updating" in warnings:
            parts.append(level + " Before updating\n" + warnings["Before updating"])
        parts.append(changes(selected, level))
        if "Known issues" in warnings:
            parts.append(level + " Known issues\n" + warnings["Known issues"])
        result = "\n\n".join(parts)
        notes(result)
        return result

    base = f"https://github.com/{REPO}/blob/v{version}"
    body = render("GitHub override", "##")
    body += f"\n\n[Installation]({base}/docs/installation.md) · [Full changelog]({base}/CHANGELOG.md)"
    dated = f"{day.day} {MONTHS[day.month-1]} {day.year}"
    entry = f"## {title} (build {code}) — {dated}\n\n" + render("Changelog override", "###") + "\n\n"
    store = re.sub(r"^## ", "", render("Fastlane override", "##"), flags=re.M)
    store = re.sub(r"\[([^]]+)\]\([^)]+\)", r"\1", store).replace("**", "").replace("`", "") + "\n"
    fastlane(store, "Shorten Fastlane override")
    return Release(version, int(code), tree, day, body, entry, store)
