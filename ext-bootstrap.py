#!/usr/bin/env python3

import argparse
import re
import sys
from pathlib import Path
from urllib.parse import urlparse

INDENT = " " * 4


def ascii_validator(value: str) -> str:
    value = value.strip()
    try:
        value.encode("ascii")
    except UnicodeEncodeError:
        raise argparse.ArgumentTypeError(f"'{value}' is not ASCII")

    return value


def find_theme_class(theme_dir: Path, theme: str) -> str:
    package_dir = theme_dir / "src" / "eu" / "kanade" / "tachiyomi" / "multisrc" / theme
    for file in package_dir.glob("*.kt"):
        if file.stem.lower() == theme:
            return file.stem

    return ""


def validate_args(args: argparse.Namespace, parser: argparse.ArgumentParser) -> None:
    if not re.fullmatch(r"(?:[a-z]{2,3}(?:-[A-Z]{2,3})?|all)", args.lang):
        parser.error(
            f"invalid language: '{args.lang}' (must be a 2- or 3-letter ISO language code, or 'all')"
        )

    baseurl = urlparse(args.baseurl)
    if baseurl.scheme != "https" or not baseurl.netloc:
        parser.error(
            f"invalid baseurl: '{args.baseurl}' (must include scheme 'https://' and a host)"
        )
    args.baseurl = f"{baseurl.scheme}://{baseurl.netloc}"

    args.dirname = re.sub(r"[^A-Za-z0-9]", "", args.extname).lower()
    if not re.fullmatch(r"[a-z][a-z0-9]*", args.dirname):
        parser.error(
            f"invalid extname: '{args.extname}' (must start with a letter once reduced to ASCII letters and digits)"
        )

    path = Path(args.path).resolve()
    if not (path / "common").is_dir() or not (path / "src").is_dir():
        parser.error(f"invalid path: '{path}' (not an extension repo directory)")
    args.path = path

    if args.multisrc:
        theme = args.multisrc.lower()
        theme_dir = path / "lib-multisrc" / theme
        if not theme_dir.is_dir():
            parser.error(
                f"invalid multisrc theme: '{theme}' (not found in '{path / 'lib-multisrc'}')"
            )

        args.multisrc = theme
        args.theme_class = find_theme_class(theme_dir, theme)
        if not args.theme_class:
            parser.error(f"invalid multisrc theme: '{theme}' (no {theme}.kt main class found)")


def get_ext_classname(extname: str) -> str:
    return "".join(word[0].upper() + word[1:] for word in re.findall(r"[A-Za-z0-9]+", extname))


def indent(lines: list[str], level: int = 1) -> list[str]:
    return [INDENT * level + line if line else line for line in lines]


def gradle_file(args: argparse.Namespace) -> str:
    keiyoushi = [f'name = "{args.extname}"']
    if args.multisrc:
        keiyoushi.append(f'theme = "{args.multisrc}"')
    keiyoushi += [
        "versionCode = 0",
        f"contentWarning = ContentWarning.{args.content_warning}",
        "",
        "source {",
    ]

    source = []
    if args.source_name:
        source.append(f'name = "{args.source_name}"')
    source += [f'lang = "{args.lang}"', f'baseUrl = "{args.baseurl}"']

    keiyoushi += indent(source) + ["}"]

    if not args.multisrc:
        keiyoushi += ["", "deeplink {", *indent(['path("/..*")']), "}"]

    lines = [
        "import io.github.keiyoushi.gradle.api.ContentWarning",
        "",
        "plugins {",
        *indent(["alias(kei.plugins.extension)"]),
        "}",
        "",
        "keiyoushi {",
        *indent(keiyoushi),
        "}",
    ]
    return "\n".join(lines) + "\n"


def multisrc_source(args: argparse.Namespace, classname: str) -> list[str]:
    return [
        f"import eu.kanade.tachiyomi.multisrc.{args.multisrc}.{args.theme_class}",
        "import keiyoushi.annotation.Source",
        "",
        "@Source",
        f"abstract class {classname} : {args.theme_class}()",
    ]


def keisource_source(classname: str) -> list[str]:
    body = [
        "override suspend fun getPopularMangaList(page: Int): MangasPage = throw UnsupportedOperationException()",
        "",
        "override suspend fun getLatestMangaList(page: Int): MangasPage = throw UnsupportedOperationException()",
        "",
        "override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage = throw UnsupportedOperationException()",
        "",
        "override suspend fun getMangaByUrl(url: HttpUrl): SManga? = throw UnsupportedOperationException()",
        "",
        "override suspend fun getMangaUpdate(",
        *indent([
            "manga: SManga,",
            "chapters: List<SChapter>,",
            "fetchDetails: Boolean,",
            "fetchChapters: Boolean,",
        ]),
        "): SMangaUpdate = throw UnsupportedOperationException()",
        "",
        "override suspend fun getPageList(chapter: SChapter): List<Page> = throw UnsupportedOperationException()",
    ]
    return [
        "import eu.kanade.tachiyomi.source.model.FilterList",
        "import keiyoushi.annotation.Source",
        "import keiyoushi.source.KeiSource",
        "import keiyoushi.source.model.MangasPage",
        "import keiyoushi.source.model.Page",
        "import keiyoushi.source.model.SChapter",
        "import keiyoushi.source.model.SManga",
        "import keiyoushi.source.model.SMangaUpdate",
        "import okhttp3.HttpUrl",
        "",
        "@Source",
        f"abstract class {classname} : KeiSource() {{",
        "",
        *indent(body),
        "}",
    ]


def source_file(args: argparse.Namespace, package: str, classname: str) -> str:
    if args.multisrc:
        body = multisrc_source(args, classname)
    else:
        body = keisource_source(classname)

    return "\n".join([f"package {package}", "", *body]) + "\n"


def main() -> None:
    parser = argparse.ArgumentParser(description="Scaffold a new extension module")
    parser.add_argument(
        "-n", "--extname", type=ascii_validator, help="Extension name", required=True
    )
    parser.add_argument(
        "--source-name",
        type=str,
        help="Source name (defaults to extname)",
    )
    parser.add_argument(
        "-l",
        "--lang",
        "--language",
        type=ascii_validator,
        help="Extension language",
        required=True,
    )
    parser.add_argument(
        "-u",
        "--baseurl",
        type=ascii_validator,
        help="Extension base URL (must be an https URL)",
        required=True,
    )
    parser.add_argument(
        "-c",
        "--content-warning",
        choices=("SAFE", "MIXED", "NSFW"),
        type=str.upper,
        default="SAFE",
        help="Content warning level",
    )
    parser.add_argument(
        "-m",
        "--multisrc",
        type=ascii_validator,
        help="multisrc theme",
    )
    parser.add_argument(
        "--path",
        type=str,
        help="Path to extension repo directory (defaults to cwd)",
        default=".",
    )
    args = parser.parse_args()
    validate_args(args, parser)

    lang_dir = args.lang.split("-")[0]
    ext_dir = args.path / "src" / lang_dir / args.dirname
    if ext_dir.exists():
        sys.exit(f"Extension directory already exists: '{ext_dir}'")

    package = f"eu.kanade.tachiyomi.extension.{lang_dir}.{args.dirname}"
    package_dir = ext_dir / "src" / Path(*package.split("."))
    package_dir.mkdir(parents=True)

    gradle_path = ext_dir / "build.gradle.kts"
    gradle_path.write_text(gradle_file(args))
    print(f"Created '{gradle_path}'")

    classname = get_ext_classname(args.extname)
    source_path = package_dir / f"{classname}.kt"
    source_path.write_text(source_file(args, package, classname))
    print(f"Created '{source_path}'")


if __name__ == "__main__":
    main()
