"""Generate a fresh, deterministic synthetic workload. Never overwrite an existing directory."""
import argparse
import hashlib
from pathlib import Path


def generate(folder):
    folder.mkdir(parents=True, exist_ok=False)
    for size in (1, 10, 50, 100):
        with (folder / f"{size}MB.log").open("wb") as out:
            for mb in range(size):
                # 5,000 x 200 bytes, one search hit per decimal MB.
                line = f"{mb:03d} INFO synthetic record ".encode()
                out.write(line.ljust(199, b".") + b"\n")
                out.write((b"INFO event ".ljust(199, b"x") + b"\n") * 4998)
                out.write(b"TEXTOTARGET".ljust(199, b" ") + b"\n")
        assert (folder / f"{size}MB.log").stat().st_size == size * 1_000_000

    samples = {
        "one-line.json": b'{"items":[' + b'123456789,' * 999999 + b'0]}',
        "wrapped.csv": b'id,message\r\n' + (b'1,"wrap,\r\n' + b"x" * 300 + b'"\r\n') * 20000,
        "unicode.txt": "A😀B e\u0301 👩🏽‍💻\nहिन्दी 日本語 العربية ಕನ್ನಡ\n".encode(),
        "mixed.txt": b"LF\nCRLF\r\nCR\rend",
        "utf16le.txt": b"\xff\xfe" + "A😀B\r\n".encode("utf-16-le"),
        "windows1252.txt": "Café €\r\n".encode("cp1252"),
        "malformed.txt": b"bad UTF-8 \xc3\x28\xff\x00",
        "readonly.txt": b"Use a read-only grant for this file.\n",
        "diagram.md": b"# Offline\n\n```mermaid\ngraph TD\n  A-->B\n```\n",
        "article.md": (b"a short sentence. " * 56 + b"end paragraph.\n\n") * 5120,
        "long.md": (b"a" * 1023 + b"\n") * 5120,
    }
    for name, data in samples.items():
        (folder / name).write_bytes(data)
    paths = sorted(folder.iterdir())
    with (folder / "SHA256SUMS").open("x") as manifest:
        for path in paths:
            digest = hashlib.sha256()
            with path.open("rb") as src:
                for chunk in iter(lambda: src.read(1024 * 1024), b""):
                    digest.update(chunk)
            print(digest.hexdigest(), path.name, sep="  ", file=manifest)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("folder", type=Path)
    generate(parser.parse_args().folder)
