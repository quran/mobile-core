"""Tests for maven_artifacts.py. Run with: python3 -m unittest discover -s scripts -p 'test_*.py'"""

import hashlib
import json
import tempfile
import unittest
from pathlib import Path
from xml.etree import ElementTree

import maven_artifacts
from maven_artifacts import Version

NOW = "20261220120000"


def add_version(repo: Path, artifact: str, version: str) -> None:
    """Writes one version of com.quran:<artifact> as Gradle publishes it, metadata included."""
    directory = repo / "com" / "quran" / artifact
    (directory / version).mkdir(parents=True)
    (directory / version / f"{artifact}-{version}.jar").write_text(f"{artifact} {version}")
    metadata = directory / "maven-metadata.xml"
    if not metadata.exists():
        metadata.write_text(
            "<metadata><groupId>com.quran</groupId>"
            f"<artifactId>{artifact}</artifactId><versioning/></metadata>"
        )


def listed_versions(site: Path, artifact: str) -> list[str]:
    root = ElementTree.parse(site / "maven" / "com" / "quran" / artifact / "maven-metadata.xml").getroot()
    return [element.text for element in root.iter("version")]


def metadata_value(site: Path, artifact: str, tag: str) -> str:
    root = ElementTree.parse(site / "maven" / "com" / "quran" / artifact / "maven-metadata.xml").getroot()
    return root.findtext(f"versioning/{tag}")


class VersionTest(unittest.TestCase):
    def test_orders_versions_as_maven_does(self):
        texts = ["0.2.0", "0.1.67", "0.2.0-rc.2", "0.2.0-rc.10", "0.10.0", "0.2.0-beta.1", "0.1.9"]
        ordered = [version.text for version in sorted(Version.parse(text) for text in texts)]
        self.assertEqual(ordered, ["0.1.9", "0.1.67", "0.2.0-beta.1", "0.2.0-rc.2", "0.2.0-rc.10", "0.2.0", "0.10.0"])

    def test_rejects_a_directory_that_is_not_a_version(self):
        self.assertIsNone(Version.parse("latest"))


class UpdateTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        root = Path(self.temp.name)
        self.site = root / "site"
        self.published = root / "published"
        self.site.mkdir()
        self.retain(keep_last=3)

    def tearDown(self):
        self.temp.cleanup()

    def retain(self, keep_last: int, keep: list[str] | None = None) -> None:
        (self.site / "retention.json").write_text(json.dumps({"keep_last": keep_last, "keep": keep or []}))

    def seed(self, artifact: str, *versions: str) -> None:
        for version in versions:
            add_version(self.site / "maven", artifact, version)

    def publish(self, artifact: str, version: str) -> None:
        add_version(self.published, artifact, version)

    def update(self, published: bool = True) -> None:
        maven_artifacts.update(self.site, self.published if published else None, NOW)

    def version_dirs(self, artifact: str) -> list[str]:
        directory = self.site / "maven" / "com" / "quran" / artifact
        return sorted((child.name for child in directory.iterdir() if child.is_dir()), key=Version.parse)

    def test_adds_the_published_version_and_keeps_the_newest_releases(self):
        self.seed("mobile-core", "0.1.0", "0.1.1", "0.1.2")
        self.publish("mobile-core", "0.2.0")

        self.update()

        self.assertEqual(self.version_dirs("mobile-core"), ["0.1.1", "0.1.2", "0.2.0"])
        self.assertEqual(listed_versions(self.site, "mobile-core"), ["0.1.1", "0.1.2", "0.2.0"])
        self.assertEqual(metadata_value(self.site, "mobile-core", "latest"), "0.2.0")
        self.assertEqual(metadata_value(self.site, "mobile-core", "release"), "0.2.0")
        self.assertEqual(metadata_value(self.site, "mobile-core", "lastUpdated"), NOW)

    def test_writes_checksums_of_the_metadata(self):
        self.publish("auth", "0.2.0")

        self.update()

        directory = self.site / "maven" / "com" / "quran" / "auth"
        data = (directory / "maven-metadata.xml").read_bytes()
        self.assertEqual((directory / "maven-metadata.xml.sha1").read_text(), hashlib.sha1(data).hexdigest())
        self.assertEqual((directory / "maven-metadata.xml.sha512").read_text(), hashlib.sha512(data).hexdigest())

    def test_keeps_listed_versions_past_the_retention_window(self):
        self.retain(keep_last=1, keep=["0.1.0"])
        self.seed("auth", "0.1.0", "0.1.1")
        self.publish("auth", "0.2.0")

        self.update()

        self.assertEqual(self.version_dirs("auth"), ["0.1.0", "0.2.0"])

    def test_keeps_a_prerelease_only_until_a_newer_release(self):
        self.seed("auth", "0.1.0", "0.2.0-rc.1")
        self.update(published=False)
        self.assertEqual(self.version_dirs("auth"), ["0.1.0", "0.2.0-rc.1"])
        self.assertEqual(metadata_value(self.site, "auth", "latest"), "0.2.0-rc.1")
        self.assertEqual(metadata_value(self.site, "auth", "release"), "0.1.0")

        self.publish("auth", "0.2.0")
        self.update()

        self.assertEqual(self.version_dirs("auth"), ["0.1.0", "0.2.0"])

    def test_counts_versions_across_artifacts(self):
        # An artifact renamed away (mobile-sync) keeps only the versions still in the window.
        self.seed("mobile-sync", "0.1.0", "0.1.1", "0.1.2")
        self.seed("auth", "0.1.0", "0.1.1", "0.1.2")
        self.publish("auth", "0.2.0")
        self.publish("mobile-core", "0.2.0")

        self.update()

        self.assertEqual(self.version_dirs("mobile-sync"), ["0.1.1", "0.1.2"])
        self.assertEqual(self.version_dirs("auth"), ["0.1.1", "0.1.2", "0.2.0"])
        self.assertEqual(self.version_dirs("mobile-core"), ["0.2.0"])

    def test_removes_an_artifact_with_no_versions_left(self):
        self.retain(keep_last=1)
        self.seed("sync-v2", "0.1.0")
        self.publish("auth", "0.2.0")

        self.update()

        self.assertFalse((self.site / "maven" / "com" / "quran" / "sync-v2").exists())
        self.assertTrue((self.site / "maven" / "com" / "quran" / "auth").exists())

    def test_replaces_a_version_published_by_an_earlier_attempt(self):
        self.seed("auth", "0.2.0")
        stale = self.site / "maven" / "com" / "quran" / "auth" / "0.2.0" / "stale.txt"
        stale.write_text("from a failed run")
        self.publish("auth", "0.2.0")

        self.update()

        self.assertFalse(stale.exists())
        self.assertTrue((stale.parent / "auth-0.2.0.jar").exists())


if __name__ == "__main__":
    unittest.main()
