"""
versions.json on the repo branch: every extension package ever published, with the last versionCode it shipped
with and that build's content hash. Entries are never dropped: a removed package keeps its entry (marked with the
date it left the index), so it continues from there if it comes back.

    {"<packageName>": {"versionCode": 106042, "contentHash": "<sha256>", "name": "Example", "removed": "2026-11-28"}}

contentHash is the hash of the build first shipped at versionCode, missing where it isn't known (published before
content hashes); removed only on removed packages. Gradle reads versionCode (PublishedVersions.kt), publish-repo.py
versionCode and contentHash; name and removed are for people reading the repo branch.
"""

import json
from collections.abc import Iterator, Mapping
from dataclasses import dataclass, field
from pathlib import Path


def lib_version_base(lib_version: str) -> int:
    """The first Android versionCode of a libVersion: "1.6" is 106000."""
    return int("".join(part.zfill(2) for part in lib_version.split("."))) * 1000


@dataclass
class PublishedPackage:
    version_code: int
    name: str
    content_hash: str | None = None
    removed: str | None = None

    @classmethod
    def from_json(cls, data: dict) -> "PublishedPackage":
        return cls(data["versionCode"], data["name"], data.get("contentHash"), data.get("removed"))

    def to_json(self) -> dict:
        data = {"versionCode": self.version_code, "name": self.name}
        if self.content_hash is not None:
            data["contentHash"] = self.content_hash
        if self.removed is not None:
            data["removed"] = self.removed
        return data


@dataclass
class Ledger(Mapping[str, PublishedPackage]):
    packages: dict[str, PublishedPackage] = field(default_factory=dict)

    @classmethod
    def load(cls, path: Path) -> "Ledger":
        data = json.loads(path.read_text(encoding="utf-8"))
        return cls({package: PublishedPackage.from_json(entry) for package, entry in data.items()})

    def save(self, path: Path) -> None:
        """One package per line, so the repo branch's history shows each version change as one line."""
        lines = [
            f"  {json.dumps(package)}: {json.dumps(entry.to_json(), sort_keys=True)}"
            for package, entry in sorted(self.packages.items())
        ]
        path.write_text("{\n" + ",\n".join(lines) + "\n}\n", encoding="utf-8")

    def __getitem__(self, package: str) -> PublishedPackage:
        return self.packages[package]

    def __iter__(self) -> Iterator[str]:
        return iter(self.packages)

    def __len__(self) -> int:
        return len(self.packages)

    def is_published(self, package: str, content_hash: str) -> bool:
        """Whether this build is the one last published for the package."""
        published = self.packages.get(package)
        return published is not None and published.content_hash == content_hash

    def publish(self, package: str, version_code: int, content_hash: str, name: str) -> None:
        self.packages[package] = PublishedPackage(version_code, name, content_hash)

    def remove(self, package: str, date: str) -> None:
        self.packages[package].removed = date

    def behind(self, index_versions: Mapping[str, int]) -> list[str]:
        """Packages the index has at a higher versionCode than the ledger."""
        return [
            package
            for package, version_code in index_versions.items()
            if package not in self.packages or self.packages[package].version_code < version_code
        ]
