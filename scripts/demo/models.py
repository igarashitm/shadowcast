#!/usr/bin/env python3
"""Fetches a speech model the app downloads (AsrModels in AsrModel.kt) into a local cache, checked.

    models.py fetch [MODEL_ID]    # default parakeet-tdt-110m; prints the folder holding its files
    models.py key [MODEL_ID]      # the files' hashes in one line, for a CI cache key

The repository, revision, file names, sizes and SHA-256 hashes are read from the app's own
catalogue, so there's one source of truth. Files go to $XDG_CACHE_HOME/shadowcast-demo/models
(~/.cache by default), one folder per model and revision, and are downloaded only once. Standard
library only.
"""

import hashlib
import os
import re
import sys
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
CATALOGUE = ROOT / "app/src/main/java/io/github/igarashitm/shadowcast/asr/AsrModel.kt"
DEFAULT = "parakeet-tdt-110m"
FILE = re.compile(r'f\(\s*AsrModel\.Role\.\w+,\s*"([^"]+)",\s*([\d_]+)(?:,\s*"([0-9a-f]{64})")?,?\s*\)')


def model(model_id: str) -> dict:
    """The catalogue entry for [model_id]: repo, revision and its files as (name, bytes, sha256 or None)."""
    source = CATALOGUE.read_text()
    start = source.find(f'id = "{model_id}"')
    if start < 0:
        sys.exit(f"{model_id} isn't in {CATALOGUE.relative_to(ROOT)}")
    end = source.find("AsrModel(", start)
    block = source[start : end if end > 0 else len(source)]
    files = [(name, int(size.replace("_", "")), sha) for name, size, sha in FILE.findall(block)]
    return {
        "id": model_id,
        "repo": re.search(r'repo = "([^"]+)"', block)[1],
        "revision": re.search(r'revision = "([0-9a-f]+)"', block)[1],
        "files": files,
    }


def sha256(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as file:
        for chunk in iter(lambda: file.read(1 << 20), b""):
            digest.update(chunk)
    return digest.hexdigest()


def intact(path: Path, size: int, sha: str | None) -> bool:
    return path.is_file() and path.stat().st_size == size and (sha is None or sha256(path) == sha)


def fetch(model_id: str) -> Path:
    entry = model(model_id)
    cache = Path(os.environ.get("XDG_CACHE_HOME", Path.home() / ".cache"))
    folder = cache / "shadowcast-demo/models" / model_id / entry["revision"]
    folder.mkdir(parents=True, exist_ok=True)
    for name, size, sha in entry["files"]:
        path = folder / name
        if intact(path, size, sha):
            continue
        url = f"https://huggingface.co/{entry['repo']}/resolve/{entry['revision']}/{name}"
        print(f"Downloading {name} ({size // 1_000_000} MB)", file=sys.stderr)
        partial = path.with_suffix(path.suffix + ".part")
        with urllib.request.urlopen(url) as response, partial.open("wb") as out:
            while chunk := response.read(1 << 20):
                out.write(chunk)
        if not intact(partial, size, sha):
            partial.unlink()
            sys.exit(f"{name} doesn't match the catalogue's size or SHA-256")
        partial.rename(path)
    return folder


def main() -> None:
    if len(sys.argv) not in (2, 3) or sys.argv[1] not in ("fetch", "key"):
        sys.exit(__doc__)
    model_id = sys.argv[2] if len(sys.argv) == 3 else DEFAULT
    if sys.argv[1] == "fetch":
        print(fetch(model_id))
    else:
        entry = model(model_id)
        print("-".join([model_id, entry["revision"][:12]] + [(sha or str(size))[:12] for _, size, sha in entry["files"]]))


if __name__ == "__main__":
    main()
