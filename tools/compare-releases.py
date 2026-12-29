"""Compare unsigned universal APKs from independent builds, including ZIP metadata."""
import argparse
import filecmp
import hashlib
from pathlib import Path
from zipfile import ZipFile


def inspect(path):
    with ZipFile(path) as apk:
        if len(apk.namelist()) != len(set(apk.namelist())):
            raise SystemExit(f"Duplicate ZIP entries in {path}")
        libraries = {p for p in apk.namelist() if p.startswith("lib/") and p.endswith(".so")}
        expected = {f"lib/{abi}/libeditor_core.so" for abi in ("arm64-v8a", "x86_64")}
        if libraries != expected:
            raise SystemExit(f"Expected both Texto native libraries in {path}, found {libraries}")
        return {name: hashlib.sha256(apk.read(name)).digest() for name in apk.namelist()}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("first", type=Path)
    parser.add_argument("second", type=Path)
    args = parser.parse_args()
    if args.first.samefile(args.second):
        parser.error("Supply two independently built APKs")
    first, second = inspect(args.first), inspect(args.second)
    for path in (args.first, args.second):
        print(hashlib.sha256(path.read_bytes()).hexdigest(), path)
    if not filecmp.cmp(args.first, args.second, shallow=False):
        for name in sorted(first.keys() | second.keys()):
            if first.get(name) != second.get(name):
                print("Different or missing entry", name)
        if first == second:
            print("Entry contents match. Inspect ZIP order, timestamps, alignment and signing blocks.")
        raise SystemExit("APK bytes differ")
    print("Universal APK bytes match")


if __name__ == "__main__":
    main()
