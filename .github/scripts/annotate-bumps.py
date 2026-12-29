"""Annotates a PR that bumps the version of many extensions, directly or through their theme.

Usage: annotate-bumps.py <base-ref>  (run from the repository root)
"""

import re
import subprocess
import sys
from pathlib import Path

# madara, mangathemesia and zeistmanga have more users than this
THRESHOLD = 30
VERSION_REGEX = re.compile(r"^\s*(?:baseVersionCode|versionCode)\s*=\s*(\d+)", re.MULTILINE)
THEME_REGEX = re.compile(r"""^\s*theme\s*=\s*["'](\w+)["']""", re.MULTILINE)


def git(*args: str) -> str:
    return subprocess.run(["git", *args], capture_output=True, encoding="utf-8", check=True).stdout


def bumped(base: str, modules: str) -> list[Path]:
    """The build files whose version differs from the base, without added ones."""
    pathspec = f":(glob){modules}/build.gradle.kts"
    files = git("diff", "--name-only", "--diff-filter=M", base, "HEAD", "--", pathspec).splitlines()
    return [
        Path(file)
        for file in files
        if VERSION_REGEX.findall(git("show", f"{base}:{file}")) != VERSION_REGEX.findall(Path(file).read_text("utf-8"))
    ]


def main() -> None:
    base = sys.argv[1]
    extensions = set(bumped(base, "src/*/*"))
    themes: dict[Path, set[Path]] = {file: set() for file in bumped(base, "lib-multisrc/*")}

    if themes:
        for file in Path("src").glob("*/*/build.gradle.kts"):
            if match := THEME_REGEX.search(file.read_text("utf-8")):
                theme = Path("lib-multisrc", match[1], "build.gradle.kts")
                if theme in themes:
                    themes[theme].add(file)

    total = len(extensions.union(*themes.values()))
    if total < THRESHOLD:
        return

    print(f"::warning title=Version bumps::Extensions bumped by this PR: {total}")
    for file, users in sorted(themes.items(), key=lambda item: -len(item[1])):
        content = file.read_text("utf-8")
        line = content.count("\n", 0, VERSION_REGEX.search(content).start(1)) + 1
        print(f"::warning file={file.as_posix()},line={line},title=Version bumps::Extensions bumped: {len(users)}")


if __name__ == "__main__":
    main()
