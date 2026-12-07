#!/usr/bin/env python3
"""Build a self-contained CurseForge-importable PotatoCraft client profile ZIP."""

from __future__ import annotations

import argparse
import hashlib
import json
import re
import sys
import urllib.error
import urllib.parse
import urllib.request
import zipfile
from pathlib import Path
from typing import Any


MC_VERSION = "26.3"
USER_AGENT = "PotatoCraft-PackBuilder/1.0"


def request_json(url: str) -> Any:
    request = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
    with urllib.request.urlopen(request, timeout=90) as response:
        return json.loads(response.read().decode("utf-8"))


def download_file(file_data: dict[str, Any], destination: Path, label: str) -> None:
    url = file_data.get("url")
    filename = file_data.get("filename")
    hashes = file_data.get("hashes") or {}
    expected = hashes.get("sha512")
    if not url or not filename or not expected:
        raise RuntimeError(f"{label}: Modrinth did not provide a URL, filename, and SHA-512 hash.")

    request = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
    with urllib.request.urlopen(request, timeout=180) as response:
        payload = response.read()

    actual = hashlib.sha512(payload).hexdigest()
    if actual.lower() != str(expected).lower():
        raise RuntimeError(f"{label}: SHA-512 validation failed.")

    destination.mkdir(parents=True, exist_ok=True)
    target = destination / Path(filename).name
    target.write_bytes(payload)
    print(f"[OK] {label}: {target.name} ({len(payload):,} bytes)")


def primary_file(version: dict[str, Any], label: str) -> dict[str, Any]:
    files = version.get("files") or []
    if not files:
        raise RuntimeError(f"{label}: selected Modrinth version has no files.")
    return next((item for item in files if item.get("primary")), files[0])


def version_tuple(value: str) -> tuple[int, ...]:
    match = re.match(r"^(\d+(?:\.\d+)*)(?:\+.*)?$", value)
    if not match:
        return ()
    return tuple(int(part) for part in match.group(1).split("."))


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--manifest", required=True, type=Path)
    parser.add_argument("--jar", required=True, type=Path)
    parser.add_argument("--output", required=True, type=Path)
    args = parser.parse_args()

    manifest = json.loads(args.manifest.read_text(encoding="utf-8"))
    if not args.jar.is_file():
        raise RuntimeError(f"PotatoCraft JAR does not exist: {args.jar}")

    version = str(manifest["version"])
    loader_version = str(manifest["loader"]["minimum"])
    mods_dir = args.output.parent / "curseforge-profile" / "overrides" / "mods"
    profile_root = mods_dir.parent.parent
    mods_dir.mkdir(parents=True, exist_ok=True)

    # Bundle the exact tested PotatoCraft build and its runtime dependencies.
    (mods_dir / args.jar.name).write_bytes(args.jar.read_bytes())

    api = next(item for item in manifest["mods"] if item["name"] == "Fabric API")
    download_file(fetch_fabric_api(str(api["minimum"])), mods_dir, "Fabric API")

    # CurseForge imports this standard profile manifest and copies overrides
    # into the new instance. Keeping files empty is intentional: every required
    # mod is bundled under overrides/mods, including our GitHub-hosted JAR.
    curseforge_manifest = {
        "minecraft": {
            "version": MC_VERSION,
            "modLoaders": [{"id": f"fabric-{loader_version}", "primary": True}],
        },
        "manifestType": "minecraftModpack",
        "manifestVersion": 1,
        "name": "PotatoCraft Fabric 26.3",
        "version": version,
        "author": "wtffidy",
        "files": [],
        "overrides": "overrides",
    }
    (profile_root / "manifest.json").write_text(
        json.dumps(curseforge_manifest, indent=2) + "\n",
        encoding="utf-8",
    )

    args.output.parent.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(args.output, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=6) as archive:
        archive.write(profile_root / "manifest.json", "manifest.json")
        for file in sorted((profile_root / "overrides").rglob("*")):
            if file.is_file():
                archive.write(file, file.relative_to(profile_root).as_posix())

    with zipfile.ZipFile(args.output, "r") as archive:
        names = set(archive.namelist())
        required = {"manifest.json"}
        if not required.issubset(names) or not any(name.startswith("overrides/mods/") for name in names):
            raise RuntimeError("Generated CurseForge ZIP is missing its manifest or bundled mods.")

    print(f"[OK] Minimal PotatoCraft CurseForge import ZIP created: {args.output} ({args.output.stat().st_size:,} bytes)")
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except (KeyError, OSError, ValueError, urllib.error.URLError, RuntimeError, StopIteration) as error:
        print(f"[ERROR] {error}", file=sys.stderr)
        raise SystemExit(1)
