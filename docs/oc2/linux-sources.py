"""Assemble the source companion for distribution alongside a MessTech release."""
import hashlib
import shutil
import sys
import urllib.request
import zipfile
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

MEDIA = Path(__file__).resolve().parents[2] / "src/main/resources/META-INF/oc2/media"
MANIFEST = MEDIA / "SEDNA-LINUX-SOURCES.txt"


def matches(path, digest):
    h = hashlib.sha512() if len(digest) == 128 else hashlib.sha256()
    with path.open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            h.update(block)
    return h.hexdigest() == digest


def download(row):
    digest, name, url = row
    # Store by digest so that even NetBSD's queue.h?rev=1.70 works on Windows.
    dest = cache / digest
    if dest.exists() and matches(dest, digest):
        return dest
    urls = [url]
    if name.startswith("dl/"):
        mirror = "https://sources.buildroot.net/" + name[3:].replace("?", "%3F")
        if mirror != url:
            urls.append(mirror)
    part = dest.with_suffix(".part")
    for location in urls:
        try:
            with urllib.request.urlopen(location, timeout=90) as src, part.open("wb") as target:
                shutil.copyfileobj(src, target, 1024 * 1024)
            if not matches(part, digest):
                raise ValueError("unexpected source digest")
            part.replace(dest)
            print("OK", name, flush=True)
            return dest
        except (OSError, ValueError) as error:
            print(location, error, file=sys.stderr, flush=True)
    raise SystemExit("Missing source for " + name)


if __name__ == "__main__":
    if len(sys.argv) != 2:
        raise SystemExit("Usage: python docs/oc2/linux-sources.py OUTPUT_DIRECTORY")
    output = Path(sys.argv[1])
    cache = output / "cache"
    cache.mkdir(parents=True, exist_ok=True)
    rows = [line.split() for line in MANIFEST.read_text("utf-8").splitlines() if line and not line.startswith("#")]
    with ThreadPoolExecutor(max_workers=3) as workers:
        archives = list(workers.map(download, rows))
    bundle = output / "sedna-buildroot-0.2.12-sources.zip"
    with zipfile.ZipFile(bundle.with_suffix(".part"), "w") as archive:
        for path, (_, name, _) in zip(archives, rows):
            archive.write(path, name)
        for name in ("SEDNA-LINUX-SOURCES.txt", "SEDNA-LINUX-LICENSES.zip", "SOURCES.txt"):
            archive.write(MEDIA / name, name)
    bundle.with_suffix(".part").replace(bundle)
    print(bundle)
