#!/usr/bin/env python3
"""Maintains the Maven repository that quran/mobile-core-artifacts serves with GitHub Pages.

    maven_artifacts.py update --site <artifacts checkout> [--published <dir>] [--now <yyyyMMddHHmmss>]

Copies every version in --published (a Maven repository that `./gradlew publishToGitHubPages` wrote) into
<site>/maven, removes the versions <site>/retention.json no longer keeps, and rewrites each artifact's
maven-metadata.xml and its checksums from the versions left. Without --published it only trims and rewrites,
which is how a retention.json change takes effect.

retention.json holds {"keep_last": N, "keep": ["x.y.z", ...]}: the newest N releases stay, as do the versions
in "keep" (for an app branch that still builds against one). A prerelease such as 1.2.0-rc.1 stays only while
no release is newer than it. Versions are counted across every artifact, so all of a release's artifacts come
and go together.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import re
import shutil
import sys
from dataclasses import dataclass
from datetime import datetime, timezone
from pathlib import Path
from xml.etree import ElementTree

METADATA = "maven-metadata.xml"
CHECKSUMS = {"md5": hashlib.md5, "sha1": hashlib.sha1, "sha256": hashlib.sha256, "sha512": hashlib.sha512}
VERSION_PATTERN = re.compile(r"^(\d+)\.(\d+)\.(\d+)(?:-([0-9A-Za-z.-]+))?$")


@dataclass(frozen=True, order=True)
class Version:
    """A semver-like version, ordered as Maven orders them: a prerelease comes before its release."""

    major: int
    minor: int
    patch: int
    # (1,) for a release, which sorts after every prerelease (0, ...) of the same version.
    prerelease_key: tuple
    text: str

    @property
    def is_prerelease(self) -> bool:
        return self.prerelease_key[0] == 0

    @staticmethod
    def parse(text: str) -> "Version | None":
        match = VERSION_PATTERN.match(text)
        if not match:
            return None
        major, minor, patch, prerelease = match.groups()
        key: tuple = (1,)
        if prerelease:
            # Numeric identifiers sort numerically and before alphanumeric ones, as in semver.
            key = (0,) + tuple((0, int(part), "") if part.isdigit() else (1, 0, part) for part in prerelease.split("."))
        return Version(int(major), int(minor), int(patch), key, text)


def find_artifacts(maven_root: Path) -> list[Path]:
    """Artifact directories: those holding a maven-metadata.xml next to version directories."""
    return sorted(path.parent for path in maven_root.rglob(METADATA) if path.parent.is_dir())


def artifact_versions(artifact: Path) -> list[Version]:
    versions = []
    for child in artifact.iterdir():
        if child.is_dir():
            version = Version.parse(child.name)
            if version is None:
                raise SystemExit(f"{child}: not a version directory")
            versions.append(version)
    return sorted(versions)


def versions_to_keep(versions: set[Version], keep_last: int, keep: set[str]) -> set[Version]:
    releases = sorted(version for version in versions if not version.is_prerelease)
    kept = set(releases[-keep_last:]) if keep_last > 0 else set()
    newest_release = releases[-1] if releases else None
    kept |= {version for version in versions if version.is_prerelease and (newest_release is None or version > newest_release)}
    kept |= {version for version in versions if version.text in keep}
    return kept


def copy_published(published: Path, maven_root: Path) -> list[str]:
    """Copies each published version directory into the site, replacing a copy from an earlier attempt."""
    copied = []
    for artifact in find_artifacts(published):
        relative = artifact.relative_to(published)
        (maven_root / relative).mkdir(parents=True, exist_ok=True)
        # A new artifact needs its metadata for the coordinates; write_metadata rewrites it afterwards.
        if not (maven_root / relative / METADATA).exists():
            shutil.copy2(artifact / METADATA, maven_root / relative / METADATA)
        for version in artifact_versions(artifact):
            source = artifact / version.text
            target = maven_root / relative / version.text
            if target.exists():
                shutil.rmtree(target)
            shutil.copytree(source, target)
            copied.append(f"{relative.as_posix()}/{version.text}")
    return copied


def read_coordinates(metadata: Path) -> tuple[str, str]:
    root = ElementTree.parse(metadata).getroot()
    group_id, artifact_id = root.findtext("groupId"), root.findtext("artifactId")
    if not group_id or not artifact_id:
        raise SystemExit(f"{metadata}: missing groupId or artifactId")
    return group_id, artifact_id


def write_metadata(artifact: Path, versions: list[Version], now: str) -> None:
    metadata = artifact / METADATA
    group_id, artifact_id = read_coordinates(metadata)
    releases = [version for version in versions if not version.is_prerelease]
    # <release> is the newest release; with only prereleases left, the newest of those, as Gradle writes it.
    release = (releases or versions)[-1]
    lines = [
        '<?xml version="1.0" encoding="UTF-8"?>',
        "<metadata>",
        f"  <groupId>{group_id}</groupId>",
        f"  <artifactId>{artifact_id}</artifactId>",
        "  <versioning>",
        f"    <latest>{versions[-1].text}</latest>",
        f"    <release>{release.text}</release>",
        "    <versions>",
        *(f"      <version>{version.text}</version>" for version in versions),
        "    </versions>",
        f"    <lastUpdated>{now}</lastUpdated>",
        "  </versioning>",
        "</metadata>",
        "",
    ]
    data = "\n".join(lines).encode()
    metadata.write_bytes(data)
    for extension, algorithm in CHECKSUMS.items():
        (artifact / f"{METADATA}.{extension}").write_text(algorithm(data).hexdigest())


def update(site: Path, published: Path | None, now: str) -> None:
    retention = json.loads((site / "retention.json").read_text())
    keep_last = int(retention["keep_last"])
    keep = set(retention.get("keep", []))
    maven_root = site / "maven"
    maven_root.mkdir(exist_ok=True)

    if published is not None:
        for line in copy_published(published, maven_root):
            print(f"added {line}")

    artifacts = find_artifacts(maven_root)
    all_versions = {version for artifact in artifacts for version in artifact_versions(artifact)}
    kept = versions_to_keep(all_versions, keep_last, keep)
    missing = keep - {version.text for version in all_versions}
    if missing:
        print(f"warning: retention.json keeps versions the repository doesn't have: {', '.join(sorted(missing))}")

    for artifact in artifacts:
        versions = artifact_versions(artifact)
        for version in versions:
            if version not in kept:
                shutil.rmtree(artifact / version.text)
        remaining = [version for version in versions if version in kept]
        name = artifact.relative_to(maven_root).as_posix()
        if remaining:
            write_metadata(artifact, remaining, now)
            print(f"{name}: {len(remaining)} versions, {remaining[0].text} to {remaining[-1].text}")
        else:
            shutil.rmtree(artifact)
            print(f"{name}: removed, no versions left")

    # Drop the group directories that removed artifacts leave empty.
    for directory in sorted(maven_root.rglob("*"), key=lambda path: len(path.parts), reverse=True):
        if directory.is_dir() and not any(directory.iterdir()):
            directory.rmdir()


def main(argv: list[str]) -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    subcommands = parser.add_subparsers(dest="command", required=True)
    update_parser = subcommands.add_parser("update", help="add published versions, trim, and rewrite the metadata")
    update_parser.add_argument("--site", type=Path, required=True, help="checkout of quran/mobile-core-artifacts")
    update_parser.add_argument("--published", type=Path, help="Maven repository that publishToGitHubPages wrote")
    update_parser.add_argument("--now", default=datetime.now(timezone.utc).strftime("%Y%m%d%H%M%S"))
    args = parser.parse_args(argv)
    update(args.site, args.published, args.now)


if __name__ == "__main__":
    main(sys.argv[1:])
