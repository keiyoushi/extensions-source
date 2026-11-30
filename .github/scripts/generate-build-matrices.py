import itertools
import json
import math
import os
import re
import subprocess
import sys
from functools import cache
from pathlib import Path

EXTENSION_REGEX = re.compile(r"^src/(?P<lang>\w+)/(?P<extension>\w+)")
MULTISRC_LIB_REGEX = re.compile(r"^lib-multisrc/(?P<multisrc>\w+)")
LIB_REGEX = re.compile(r"^lib/(?P<lib>\w+)")
MODULE_REGEX = re.compile(r"^:src:(?P<lang>\w+):(?P<extension>\w+)$")
PKG_NAME_REGEX = re.compile(r"""pkgName\s*=\s*["']([^"']+)["']""")
# Packages that keep their published version (see find-skip-bump.py)
HELD_EXTENSIONS_FILE = ".github/held-extensions.txt"
CORE_FILES_REGEX = re.compile(
    r"^(common/|compiler/|core/|gradle/|build\.gradle\.kts|gradle\.properties|settings\.gradle\.kts|\.github/scripts/(publish-repo\.py|versions\.py|index))"
)

def run_command(command: str) -> str:
    result = subprocess.run(command, capture_output=True, text=True, shell=True)
    if result.returncode != 0:
        print(result.stderr.strip())
        sys.exit(result.returncode)
    return result.stdout.strip()


def parse_held_extensions(content: str) -> set[str]:
    """package suffixes listed in HELD_EXTENSIONS_FILE: one per line, # starts a comment"""
    content = content.removeprefix("\ufeff")
    return {suffix for line in content.splitlines() if (suffix := line.split("#", 1)[0].strip())}


def held_extensions_at(ref: str) -> set[str]:
    result = subprocess.run(
        ["git", "show", f"{ref}:{HELD_EXTENSIONS_FILE}"], capture_output=True, text=True, check=False
    )
    return parse_held_extensions(result.stdout) if result.returncode == 0 else set()


def held_extensions(head: str = "") -> set[str]:
    """the held package suffixes at head, or in the working tree"""
    if head:
        return held_extensions_at(head)
    path = Path(HELD_EXTENSIONS_FILE)
    return parse_held_extensions(path.read_text("utf-8")) if path.is_file() else set()


def check_held_extensions() -> None:
    """exits when HELD_EXTENSIONS_FILE lists a suffix no module in the working tree has"""
    if unknown := held_extensions() - module_suffixes().keys():
        sys.exit(f"{HELD_EXTENSIONS_FILE}: no extension has the package suffix {', '.join(map(repr, sorted(unknown)))}")


def module_suffixes() -> dict[str, tuple[str, str]]:
    """every module in the working tree by its package suffix"""
    return {
        resolve_module_suffix("", lang.name, extension.name): (lang.name, extension.name)
        for lang in Path("src").iterdir()
        for extension in lang.iterdir()
    }


def read_build_file_at(ref: str, lang: str, extension: str) -> str | None:
    """a module's build file at ref, None if the module didn't exist there"""
    result = subprocess.run(
        f"git show {ref}:src/{lang}/{extension}/build.gradle.kts",
        capture_output=True,
        text=True,
        shell=True,
        check=False,
    )
    return result.stdout if result.returncode == 0 else None


def suffix_from_build_file(content: str | None, lang: str, extension: str) -> str:
    """the DSL override (pkgName) if set, else the directory-derived default"""
    match = PKG_NAME_REGEX.search(content or "")
    return match.group(1) if match else f"{lang}.{extension}"


def resolve_module_suffix(ref: str, lang: str, extension: str) -> str:
    """
    returns the effective applicationId suffix of a module, read from the
    working tree, or from the base ref if the module was deleted
    """
    build_file = Path("src", lang, extension, "build.gradle.kts")
    if build_file.is_file():
        content = build_file.read_text("utf-8")
    else:
        content = read_build_file_at(ref, lang, extension) if ref else None
    return suffix_from_build_file(content, lang, extension)


@cache
def changed_module_suffixes(ref: str, lang: str, extension: str) -> set[str]:
    """
    the suffixes a changed module had at the base ref and has now: a changed
    pkgName replaces the old package, so both are rebuilt or dropped
    """
    suffixes = {resolve_module_suffix(ref, lang, extension)}
    if ref and (content := read_build_file_at(ref, lang, extension)) is not None:
        suffixes.add(suffix_from_build_file(content, lang, extension))
    return suffixes


def resolve_dependent_libs(libs: set[str]) -> set[str]:
    """
    returns all libs which depend on any of the passed libs (/lib),
    recursively resolving transitive dependencies
    """
    if not libs:
        return set()

    all_dependent_libs = set()
    to_process = set(libs)

    while to_process:
        current_libs = to_process
        to_process = set()

        lib_dependency = re.compile(
            rf"project\([\"']:(?:lib):({'|'.join(map(re.escape, current_libs))})[\"']\)"
        )

        for lib in Path("lib").iterdir():
            if lib.name in all_dependent_libs or lib.name in libs:
                continue

            build_file = lib / "build.gradle.kts"
            if not build_file.is_file():
                continue

            content = build_file.read_text("utf-8")

            if lib_dependency.search(content):
                all_dependent_libs.add(lib.name)
                to_process.add(lib.name)

    return all_dependent_libs


def resolve_multisrc_lib(libs: set[str]) -> set[str]:
    """
    returns all multisrc which depend on any of the
    passed libs (/lib)
    """
    if not libs:
        return set()

    lib_dependency = re.compile(
        rf"project\([\"']:(?:lib):({'|'.join(map(re.escape, libs))})[\"']\)"
    )

    multisrcs = set()

    for multisrc in Path("lib-multisrc").iterdir():
        build_file = multisrc / "build.gradle.kts"
        if not build_file.is_file():
            continue

        content = build_file.read_text("utf-8")

        if (lib_dependency.search(content)):
            multisrcs.add(multisrc.name)

    return multisrcs

def resolve_ext(multisrcs: set[str], libs: set[str]) -> set[tuple[str, str]]:
    """
    returns all extensions which depend on any of the
    passed multisrcs or libs
    """
    if not multisrcs and not libs:
        return set()

    multisrc_pattern = '|'.join(map(re.escape, multisrcs)) if multisrcs else None
    lib_pattern = '|'.join(map(re.escape, libs)) if libs else None

    patterns = []
    if multisrc_pattern:
        patterns.append(rf"theme\s*=\s*['\"]({multisrc_pattern})['\"]")
    if lib_pattern:
        patterns.append(rf"project\([\"']:(?:lib):({lib_pattern})[\"']\)")

    regex = re.compile('|'.join(patterns))

    extensions = set()

    for lang in Path("src").iterdir():
        for extension in lang.iterdir():
            build_file = extension / "build.gradle.kts"
            if not build_file.is_file():
                continue

            content = build_file.read_text("utf-8")

            if regex.search(content):
                extensions.add((lang.name, extension.name))

    return extensions

def get_module_list(ref: str, head: str = "") -> tuple[list[str], list[str], list[str], bool]:
    """modules changed between ref and head (the working tree by default)"""
    diff_output = run_command(f"git diff --name-status {ref} {head}").splitlines()

    changed_files = [
        file
        for line in diff_output
        for file in line.split("\t", 2)[1:]
    ]

    modules = set()
    multisrcs = set()
    libs = set()
    deleted = set()
    released = set()
    core_files_changed = False

    for file in (Path(x).as_posix() for x in changed_files):
        if CORE_FILES_REGEX.search(file):
            core_files_changed = True

        elif match := EXTENSION_REGEX.search(file):
            lang = match.group("lang")
            extension = match.group("extension")
            if Path("src", lang, extension).is_dir():
                modules.add(f':src:{lang}:{extension}')
            deleted.update(changed_module_suffixes(ref, lang, extension))

        elif match := MULTISRC_LIB_REGEX.search(file):
            multisrc = match.group("multisrc")
            if Path("lib-multisrc", multisrc).is_dir():
                multisrcs.add(multisrc)

        elif match := LIB_REGEX.search(file):
            lib = match.group("lib")
            if Path("lib", lib).is_dir():
                libs.add(lib)

        elif file == HELD_EXTENSIONS_FILE:
            # Packages taken off the list ship what they missed while held
            released = held_extensions_at(ref) - held_extensions(head)

    if released:
        suffixes = module_suffixes()
        for suffix in released & suffixes.keys():
            lang, extension = suffixes[suffix]
            modules.add(f":src:{lang}:{extension}")
            deleted.add(suffix)

    if core_files_changed:
        (all_modules, all_deleted) = get_all_modules(ref)

        # update existing set so we include deleted extensions
        modules.update(all_modules)
        deleted.update(all_deleted)

        return sorted(modules), sorted(deleted), get_all_lint_modules(), True

    # Resolve libs that depend on the changed libs (recursively)
    libs.update(
        resolve_dependent_libs(libs)
    )

    # Resolve multisrcs that depend on the changed libs
    multisrcs.update(
        resolve_multisrc_lib(libs)
    )

    # Resolve extensions that depend on the changed multisrcs or libs
    extensions = resolve_ext(multisrcs, libs)
    modules.update([f":src:{lang}:{extension}" for lang, extension in extensions])
    deleted.update([resolve_module_suffix(ref, lang, extension) for lang, extension in extensions])

    lint_modules = {
        *(f":lib:{lib}" for lib in libs),
        *(f":lib-multisrc:{multisrc}" for multisrc in multisrcs),
    }

    return sorted(modules), sorted(deleted), sorted(lint_modules), False

def get_all_modules(ref: str) -> tuple[list[str], list[str]]:
    modules = []
    deleted = []
    for lang in Path("src").iterdir():
        for extension in lang.iterdir():
            modules.append(f":src:{lang.name}:{extension.name}")
            deleted.append(resolve_module_suffix(ref, lang.name, extension.name))
    return modules, deleted


def get_all_lint_modules() -> list[str]:
    modules = [":core"]
    modules.extend(
        f":{directory}:{module.name}"
        for directory in ("lib", "lib-multisrc")
        for module in Path(directory).iterdir()
        if (module / "build.gradle.kts").is_file()
    )
    return sorted(modules)


def create_matrix(modules: list[str]) -> dict:
    chunk_size = int(os.getenv("CI_CHUNK_SIZE", 65))
    # More chunks than the runners that can start at once only queue behind the first ones
    if max_chunks := int(os.getenv("CI_MAX_CHUNKS") or 0):
        chunk_size = max(chunk_size, math.ceil(len(modules) / max_chunks))
    return {
        "chunk": [
            {"number": i + 1, "modules": chunk}
            for i, chunk in enumerate(itertools.batched(modules, chunk_size))
        ]
    }


def main() -> None:
    _, ref = sys.argv
    check_held_extensions()
    modules, deleted, lint_modules, is_full_rebuild = get_module_list(ref)

    matrix = create_matrix(modules)

    print(
        f"Module chunks to build:\n{json.dumps(matrix, indent=2)}\n\n"
        f"Modules to lint:\n{json.dumps(lint_modules, indent=2)}\n\n"
        f"Module to delete:\n{json.dumps(deleted, indent=2)}"
    )

    if os.getenv("CI") == "true":
        with open(os.getenv("GITHUB_OUTPUT"), 'a') as out_file:
            out_file.write(f"matrix={json.dumps(matrix)}\n")
            out_file.write(f"lint_modules={json.dumps(lint_modules)}\n")
            out_file.write(f"delete={json.dumps(deleted)}\n")
            if is_full_rebuild:
                out_file.write("full_rebuild=true\n")

if __name__ == '__main__':
    main()
