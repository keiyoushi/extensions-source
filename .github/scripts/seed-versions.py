"""
Builds versions.json, the published version of every extension package that ever existed, from history. Run once
before CI versions extensions from it, right before merging so no publish runs in between, from an
extensions-source checkout with full history:

    git clone -b repo https://github.com/keiyoushi/extensions ../repo-branch
    python .github/scripts/seed-versions.py ../repo-branch ../repo-branch/versions.json
    git -C ../repo-branch rm -q release-assets.json
    git -C ../repo-branch add versions.json
    git -C ../repo-branch commit -m "Add versions.json" && git -C ../repo-branch push

Published packages come from every index.json on the repo branch: the versionCode users were offered, with the
content hash first shipped at it. Modules removed from the source tree before the repo branch's history begins
come from the git history of src/: their last build file gives the name and the version they shipped with.
"""

import json
import re
import subprocess
import sys
from collections.abc import Iterator
from dataclasses import dataclass
from functools import cache, cached_property
from pathlib import Path

from versions import Ledger, PublishedPackage, lib_version_base

EXTENSION_PREFIX = "eu.kanade.tachiyomi.extension"
# Content hashes only exist since #20334; before that release-assets.json held file hashes
CONTENT_HASH_REGEX = re.compile(r"^[0-9a-f]{64}$")


@dataclass(frozen=True)
class Git:
    cwd: Path | None = None

    def __call__(self, *args: str) -> str:
        return subprocess.run(["git", *args], cwd=self.cwd, capture_output=True, text=True, check=True).stdout

    def show(self, rev: str, path: str) -> str | None:
        result = subprocess.run(["git", "show", f"{rev}:{path}"], cwd=self.cwd, capture_output=True, text=True)
        return result.stdout if result.returncode == 0 else None


@dataclass(frozen=True)
class Index:
    date: str
    extensions: list[dict]
    release_assets: dict

    def content_hash(self, package: str) -> str | None:
        value = self.release_assets.get(package)
        return value if isinstance(value, str) and CONTENT_HASH_REGEX.match(value) else None


def repo_branch_indexes(git: Git) -> Iterator[Index]:
    """Every published index on the repo branch, oldest first"""
    for line in git("log", "--reverse", "--format=%H %cs", "HEAD", "--", "index.json").splitlines():
        sha, date = line.split()
        yield Index(
            date,
            json.loads(git.show(sha, "index.json"))["extensionList"]["extensions"],
            json.loads(git.show(sha, "release-assets.json") or "{}"),
        )


def mine_repo_branch(git: Git) -> Ledger:
    ledger = Ledger()
    live: set[str] = set()
    for index in repo_branch_indexes(git):
        current = {ext["packageName"] for ext in index.extensions}
        for ext in index.extensions:
            package, version_code = ext["packageName"], int(ext["versionCode"])
            entry = ledger.packages.setdefault(package, PublishedPackage(0, ext["name"]))
            entry.name = ext["name"]
            entry.removed = None
            # Keep the hash of the build first shipped at a versionCode: later rebuilds at the same code
            # only reached new installs, so the next build has to get a new version
            if version_code > entry.version_code:
                entry.version_code = version_code
                entry.content_hash = index.content_hash(package)
        for package in live - current:
            ledger.remove(package, index.date)
        live = current
    return ledger


@dataclass(frozen=True)
class BuildFile:
    """An extension's build.gradle(.kts) at some commit, old ext {} and new keiyoushi {} layouts alike"""

    git: Git
    rev: str
    content: str

    def find(self, pattern: str) -> str | None:
        match = re.search(pattern, self.content)
        return match.group(1) if match else None

    @cached_property
    def name(self) -> str | None:
        return self.find(r"""extName\s*=\s*['"]([^'"]+)""") or self.find(r"""\bname\s*=\s*"([^"]+)""")

    @cached_property
    def pkg_name(self) -> str | None:
        return self.find(r"""pkgName\s*=\s*["']([^"']+)""")

    @cached_property
    def version_code(self) -> int:
        """The Android versionCode this build file shipped with"""
        own = int(self.find(r"\b(?:extVersionCode|overrideVersionCode|versionCode)\s*=\s*(\d+)") or 0)
        theme = self.find(r"""\b(?:themePkg|theme)\s*=\s*['"](\w+)""")
        lib_version = self.find(r"""libVersion\s*=\s*['"]([\d.]+)""") or "1.4"
        return lib_version_base(lib_version) + own + (theme_base_version(self.git, self.rev, theme) if theme else 0)


@cache
def theme_base_version(git: Git, rev: str, theme: str) -> int:
    content = git.show(rev, f"lib-multisrc/{theme}/build.gradle.kts") or ""
    match = re.search(r"baseVersionCode\s*=\s*(\d+)", content)
    return int(match.group(1)) if match else 0


def build_file_deletions(git: Git) -> Iterator[tuple[Path, str, str]]:
    """(build file, deleting commit, date) for every deletion of an extension's build file, newest first"""
    log = git(
        "log", "--no-renames", "--diff-filter=D", "--format=@%H %cs", "--name-only", "HEAD",
        "--", "src/*/*/build.gradle", "src/*/*/build.gradle.kts",
    )
    sha = date = ""
    for line in filter(None, log.splitlines()):
        if line.startswith("@"):
            sha, date = line[1:].split()
        else:
            yield Path(line), sha, date


def mine_source_history(git: Git) -> Ledger:
    """Every package a deleted build file declared, at the highest version any of its build files had. Packages
    still published get overwritten by mine_repo_branch."""
    ledger = Ledger()
    for path, sha, date in build_file_deletions(git):
        content = git.show(f"{sha}^", path.as_posix())
        if content is None:
            continue
        build_file = BuildFile(git, f"{sha}^", content)
        _, lang, extension = path.parent.parts
        package = f"{EXTENSION_PREFIX}.{build_file.pkg_name or f'{lang}.{extension}'}"
        if entry := ledger.get(package):
            entry.version_code = max(entry.version_code, build_file.version_code)
        else:
            name = build_file.name or extension
            ledger.packages[package] = PublishedPackage(build_file.version_code, name, removed=date)
    return ledger


def main() -> None:
    _, repo, output = sys.argv
    ledger = mine_source_history(Git())
    for package, entry in mine_repo_branch(Git(Path(repo))).items():
        if mined := ledger.get(package):
            entry.version_code = max(entry.version_code, mined.version_code)
        ledger.packages[package] = entry
    ledger.save(Path(output))

    removed = sum(entry.removed is not None for entry in ledger.values())
    print(f"{len(ledger)} packages, {len(ledger) - removed} published now, {removed} removed")


if __name__ == "__main__":
    main()
