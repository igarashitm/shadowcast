#!/usr/bin/env python3
"""Writes THIRD_PARTY.md from the version catalog, app/build.gradle.kts, the model catalogues in
the code and scripts/third-party/licences.json. With --check, fails when THIRD_PARTY.md is out of
date or a dependency has no licence entry (CI runs it that way)."""

import argparse
import json
import re
import sys
import tomllib
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
CATALOG = ROOT / "gradle/libs.versions.toml"
BUILD = ROOT / "app/build.gradle.kts"
LICENCES = Path(__file__).with_name("licences.json")
OUTPUT = ROOT / "THIRD_PARTY.md"
SRC = ROOT / "app/src/main/java/io/github/igarashitm/shadowcast"

SCOPES = {
    "implementation": "app",
    "debugImplementation": "debug builds",
    "testImplementation": "tests",
    "ksp": "build",
}


def scopes_by_alias(build: str) -> dict[str, set[str]]:
    found: dict[str, set[str]] = {}
    for config, alias in re.findall(r"^\s*(\w+)\((?:platform\()?libs\.([\w.]+)\)", build, re.M):
        found.setdefault(alias.replace(".", "-"), set()).add(SCOPES.get(config, config))
    if re.search(r"platform\(libs\.androidx\.compose\.bom\)", build):
        found.setdefault("androidx-compose-bom", set()).add("app")
    return found


def licence_for(entries: dict, coordinate: str) -> dict | None:
    group = coordinate.split(":")[0]
    return entries.get(coordinate) or entries.get(group)


TRANSLATOR = "debug translation benchmark"
JAPANESE = "app (Japanese lookups, beta), downloaded from the author's repository"


def model_rows() -> list[tuple[str, str, str, str]]:
    rows = []
    asr = (SRC / "asr/AsrModel.kt").read_text()
    in_app = set(re.findall(r'(?:PARAKEET_LARGE|PARAKEET_SMALL): AsrModel get\(\) = of\("([^"]+)"\)', asr))
    for model_id, name, repo, licence in re.findall(
        r'id = "([^"]+)",\s*name = "([^"]+)",.*?repo = "([^"]+)",.*?licence = "([^"]+)"', asr, re.S
    ):
        scope = "app (Parakeet engine)" if model_id in in_app else "debug ASR benchmark"
        rows.append((name, licence, f"https://huggingface.co/{repo}", scope))
    llm = (SRC / "ai/LlmModels.kt").read_text()
    for block in re.findall(r"^(?:        |    val \w+ = )LlmModel\((.*?)^ {4,8}\),?$", llm, re.S | re.M):
        found = re.match(r'\s*"[^"]+",\s*"([^"]+)",\s*"([^"]+)",\s*"[^"]*",\s*"[^"]*",\s*[\d_]+,\s*"[0-9a-f]+",\s*"([^"]+)"', block)
        if not found:
            continue
        name, repo, licence = found.groups()
        role = re.search(r"role = LlmModel\.Role\.(\w+)", block)
        offered = role is not None and role.group(1) != "CANDIDATE"
        if role is not None and role.group(1) == "TRANSLATOR":
            rows.append((name, f"{licence} (CyberAgent AI Lab)", f"https://huggingface.co/{repo}", TRANSLATOR))
            continue
        if role is not None and role.group(1) == "JAPANESE":
            rows.append((name, f"{licence} (Liquid AI)", f"https://huggingface.co/{repo}", JAPANESE))
            continue
        scope = "app (on-device lookups, beta) and debug benchmark" if offered else "debug LLM lookup benchmark"
        rows.append((name, licence, f"https://huggingface.co/{repo}", scope))
    scopes = {r[3] for r in rows}
    if not in_app or not {"debug LLM lookup benchmark", TRANSLATOR, JAPANESE} <= scopes:
        raise SystemExit("Couldn't read the model catalogues; update model_rows() in scripts/third-party/generate.py")
    return rows


def table(header: list[str], rows: list[list[str]]) -> str:
    lines = ["| " + " | ".join(header) + " |", "|" + "|".join("---" for _ in header) + "|"]
    lines += ["| " + " | ".join(r) + " |" for r in rows]
    return "\n".join(lines)


def link(name: str, url: str) -> str:
    return f"[{name}]({url})"


def render() -> tuple[str, list[str]]:
    catalog = tomllib.loads(CATALOG.read_text())
    known = json.loads(LICENCES.read_text())
    scopes = scopes_by_alias(BUILD.read_text())
    missing = []

    library_rows = []
    for alias, spec in sorted(catalog["libraries"].items()):
        coordinate = f'{spec["group"]}:{spec["name"]}'
        entry = licence_for(known["libraries"], coordinate)
        if entry is None:
            missing.append(coordinate)
            continue
        used = ", ".join(sorted(scopes.get(alias, {"unused"})))
        library_rows.append([f"`{coordinate}`", used, entry["licence"], link(entry["name"], entry["url"])])

    plugin_rows = []
    for alias, spec in sorted(catalog["plugins"].items()):
        entry = known["plugins"].get(spec["id"])
        if entry is None:
            missing.append(spec["id"])
            continue
        plugin_rows.append([f'`{spec["id"]}`', entry["licence"], link(entry["name"], entry["url"])])

    def rows(section: str) -> list[list[str]]:
        out = []
        for e in known[section]:
            out.append([link(e["name"], e["url"]), e["licence"]])
        return out

    models = [[link(n, u), lic, scope] for n, lic, u, scope in model_rows()]

    text = f"""# Third-party software and data

Generated by `scripts/third-party/generate.py` from `gradle/libs.versions.toml`, `app/build.gradle.kts`,
the model catalogues in the code and `scripts/third-party/licences.json`. Don't edit by hand: change those
and run `python3 scripts/third-party/generate.py`. CI checks that this file is current. Versions are left
out on purpose: they are in the catalog, and listing them would make every dependency update edit this file.

Models and dictionaries are downloaded on first use and never bundled. Credits shown in the app are in
*Settings › About › Model credits*.

## Libraries

"Used in" says where a library ends up: the app, debug builds only, tests only, or the build.

{table(["Artifact", "Used in", "Licence", "Project"], library_rows)}

## Fetched by the build

{table(["What", "Licence"], rows("fetched"))}

## Build plugins

{table(["Plugin", "Licence", "Project"], plugin_rows)}

## Bundled data

{table(["What", "Licence"], rows("bundled"))}

## Downloaded models and data

{table(["What", "Licence"], rows("downloaded"))}

### Speech recognition and language models

{table(["Model", "Licence", "Used in"], models)}

## Debug-only data

{table(["What", "Licence"], rows("debug"))}

## Test data in this repository

{table(["What", "Licence"], rows("test_data"))}
"""
    return text, missing


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--check", action="store_true", help="fail if THIRD_PARTY.md is out of date")
    args = parser.parse_args()
    text, missing = render()
    if missing:
        print("No licence entry in scripts/third-party/licences.json for: " + ", ".join(missing), file=sys.stderr)
        return 1
    if args.check:
        if not OUTPUT.exists() or OUTPUT.read_text() != text:
            print("THIRD_PARTY.md is out of date: run python3 scripts/third-party/generate.py", file=sys.stderr)
            return 1
        return 0
    OUTPUT.write_text(text)
    return 0


if __name__ == "__main__":
    sys.exit(main())
