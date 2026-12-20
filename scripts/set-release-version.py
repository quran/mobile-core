#!/usr/bin/env python3
"""Writes a release's version into gradle.properties and its version and XCFramework checksum into Package.swift.

    scripts/set-release-version.py <version> <checksum>

The Release workflow runs it for the release commit, after the XCFramework is built and its checksum known.
"""

import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent


def replace_once(path: Path, pattern: str, replacement: str) -> None:
    text = path.read_text()
    updated, count = re.subn(pattern, replacement, text, count=1, flags=re.MULTILINE)
    if count != 1:
        raise SystemExit(f"{path.name}: expected one line matching {pattern!r}")
    path.write_text(updated)


def main(argv: list[str]) -> None:
    if len(argv) != 2:
        raise SystemExit(__doc__)
    version, checksum = argv
    if not re.fullmatch(r"\d+\.\d+\.\d+(-[0-9A-Za-z.-]+)?", version):
        raise SystemExit(f"Not a release version: {version!r}")
    if not re.fullmatch(r"[0-9a-f]{64}", checksum):
        raise SystemExit(f"Not a SHA-256 checksum: {checksum!r}")
    replace_once(ROOT / "gradle.properties", r"^version=.*$", f"version={version}")
    replace_once(ROOT / "Package.swift", r'^let remoteVersion = ".*"$', f'let remoteVersion = "{version}"')
    replace_once(ROOT / "Package.swift", r'^let remoteChecksum = ".*"$', f'let remoteChecksum = "{checksum}"')


if __name__ == "__main__":
    main(sys.argv[1:])
