"""Turns the lint SARIF reports into PR annotations for the lines the PR changes.

GitHub shows at most 10 warning annotations per step, so every finding on a changed line is also
listed in the job summary. Findings on untouched lines are only counted: they predate the PR.

Usage: annotate-lint.py <base-ref>  (run from the repository root, after lintRelease)
"""

import json
import os
import re
import subprocess
import sys
from pathlib import Path
from urllib.parse import unquote, urlparse

HUNK_REGEX = re.compile(r"^@@ -\d+(?:,\d+)? \+(\d+)(?:,(\d+))? @@")


def changed_lines(base: str) -> dict[str, set[int]]:
    diff = subprocess.run(
        ["git", "diff", "--unified=0", "--no-color", base, "HEAD"],
        capture_output=True, text=True, check=True,
    ).stdout
    lines: dict[str, set[int]] = {}
    current = None
    for line in diff.splitlines():
        if line.startswith("+++ "):
            current = line[6:] if line.startswith("+++ b/") else None
        elif current and (match := HUNK_REGEX.match(line)):
            start, count = int(match[1]), int(match[2] or 1)
            lines.setdefault(current, set()).update(range(start, start + count))
    return lines


def escape(value: str, prop: bool = False) -> str:
    value = value.replace("%", "%25").replace("\r", "%0D").replace("\n", "%0A")
    return value.replace(":", "%3A").replace(",", "%2C") if prop else value


def main() -> None:
    root = Path.cwd().resolve()
    changed = changed_lines(sys.argv[1])
    on_changed, elsewhere = [], 0

    for report in sorted(root.glob("**/build/reports/lint-results-release.sarif")):
        for run in json.loads(report.read_text()).get("runs", []):
            bases = {key: value["uri"] for key, value in run.get("originalUriBaseIds", {}).items()}
            for result in run.get("results", []):
                location = result["locations"][0]["physicalLocation"]
                artifact = location["artifactLocation"]
                uri = bases.get(artifact.get("uriBaseId"), "") + artifact["uri"]
                path = Path(unquote(urlparse(uri).path))
                try:
                    file = path.resolve().relative_to(root).as_posix()
                except ValueError:
                    continue
                line = location.get("region", {}).get("startLine", 1)
                if line in changed.get(file, ()):
                    on_changed.append((result.get("level", "warning"), result["ruleId"], file, line, result["message"]["text"]))
                else:
                    elsewhere += 1

    for level, rule, file, line, message in on_changed:
        command = "error" if level == "error" else "warning"
        print(f"::{command} file={escape(file, True)},line={line},title={escape(rule, True)}::{escape(message)}")

    summary = os.environ.get("GITHUB_STEP_SUMMARY")
    if summary and (on_changed or elsewhere):
        with open(summary, "a") as out:
            out.write(f"### Lint: {len(on_changed)} finding(s) on changed lines\n\n")
            if on_changed:
                out.write("| Rule | Location | Message |\n|---|---|---|\n")
                for _, rule, file, line, message in on_changed:
                    cell = message.replace("|", "\\|")
                    out.write(f"| `{rule}` | `{file}:{line}` | {cell} |\n")
            out.write(f"\n{elsewhere} more on lines this PR does not change.\n")


if __name__ == "__main__":
    main()
