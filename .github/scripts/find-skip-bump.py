"""
Prints the package names (JSON list) whose version bump this run skips, so publish-repo.py keeps their published
apk and version: those listed in .github/held-extensions.txt, and those changed by at least one commit since the
base, where every such commit was merged from a pull request labelled SKIP_LABEL.

Which packages a commit changed is worked out against the current tree (themes, libs, pkgName). A commit that
isn't labelled and left a module that a later commit moved or deleted can't be attributed, so nothing is skipped.
"""

import importlib
import json
import os
import subprocess
import sys
from pathlib import Path

from github_utils import run_gh

matrices = importlib.import_module("generate-build-matrices")

SKIP_LABEL = "Skip version bump"
EMPTY_TREE = "4b825dc642cb6eb9a060e54bf8d69288fbee4904"
EXTENSION_PREFIX = "eu.kanade.tachiyomi.extension."
MODULE_ROOTS = (matrices.EXTENSION_REGEX, matrices.MULTISRC_LIB_REGEX, matrices.LIB_REGEX)


def git(*args: str) -> str:
    return subprocess.run(["git", *args], capture_output=True, text=True, check=True).stdout


def is_labelled(repo: str, sha: str) -> bool:
    """Whether the commit came from a merged pull request with SKIP_LABEL"""
    pulls = json.loads(run_gh("api", f"repos/{repo}/commits/{sha}/pulls"))
    return any(
        pull["merged_at"] and any(label["name"] == SKIP_LABEL for label in pull["labels"])
        for pull in pulls
    )


def exists_at(sha: str, path: str) -> bool:
    return subprocess.run(["git", "cat-file", "-e", f"{sha}:{path}"], capture_output=True).returncode == 0


def touches_moved_module(sha: str) -> bool:
    """Whether the commit changed an extension, theme or lib that it kept but the current tree doesn't have"""
    for file in git("diff", "--name-only", f"{sha}^", sha).splitlines():
        for regex in MODULE_ROOTS:
            match = regex.search(file)
            if match and not Path(match.group(0)).is_dir() and exists_at(sha, match.group(0)):
                return True
    return False


def changed_packages(sha: str) -> set[str]:
    """Package names a commit rebuilds, against its first parent"""
    modules, _, _, _ = matrices.get_module_list(f"{sha}^", sha)
    return {
        EXTENSION_PREFIX
        + matrices.resolve_module_suffix(f"{sha}^", *matrices.MODULE_REGEX.match(module).group("lang", "extension"))
        for module in modules
    }


def held_packages() -> set[str]:
    """generate-build-matrices.py checks the file before this runs"""
    return {EXTENSION_PREFIX + suffix for suffix in matrices.held_extensions()}


def released_packages(sha: str) -> set[str]:
    """Packages the commit took off the hold list"""
    released = matrices.held_extensions_at(f"{sha}^") - matrices.held_extensions_at(sha)
    return {EXTENSION_PREFIX + suffix for suffix in released}


def skipped_packages(base: str, repo: str) -> list[str]:
    if base == EMPTY_TREE:
        return []
    skipped: set[str] = set()
    bumped: set[str] = set()
    for sha in git("rev-list", "--first-parent", f"{base}..HEAD").split():
        packages = changed_packages(sha)
        moved = touches_moved_module(sha)
        if not packages and not moved:
            continue
        # Releasing a held package ships it, label or not
        bumped |= released_packages(sha)
        if is_labelled(repo, sha):
            skipped |= packages
        elif moved:
            return []
        else:
            bumped |= packages
    return sorted(skipped - bumped)


if __name__ == "__main__":
    labelled = skipped_packages(sys.argv[1], os.environ["GITHUB_REPOSITORY"])
    print(json.dumps(sorted(held_packages().union(labelled))))
