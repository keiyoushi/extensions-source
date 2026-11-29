import gzip
import hashlib
import html
import json
import math
import sys
import time
from datetime import UTC, datetime
from pathlib import Path

import index_pb2
from github_utils import REPO_NAME, run_gh
from google.protobuf import json_format
from versions import Ledger

# Artifacts downloaded from the build jobs: per extension, the source metadata JSON emitted by its
# assembleRelease, with the release apk and jar in the same build dir.
ARTIFACTS_DIR = Path.home() / "apk-artifacts"

# The checked-out `repo` branch we publish into (the working directory).
REPO_DIR = Path.cwd()
VERSIONS_PATH = REPO_DIR / "versions.json"
# The extensions-source commit the repo branch was last published from (checked in build_push.yml)
SOURCE_COMMIT_PATH = REPO_DIR / "source-commit"

SOURCE_DIR = Path(__file__).resolve().parents[2]
ICON_FILE = "res/mipmap-xhdpi/ic_launcher.png"
ICON_BASE_URL = "https://cdn.jsdelivr.net/gh/keiyoushi/extensions-source@main"

EXTENSION_PREFIX = "eu.kanade.tachiyomi.extension."
RELEASE_BASE_URL = f"https://github.com/{REPO_NAME}/releases/download"
ASSET_LIMIT = 495  # Actual limit is 1000 but we upload 2 items per extension.
UPLOAD_CHUNK_SIZE = 80
UPLOAD_CHUNK_INTERVAL = 30

STALE_RUN_HINT = (
    "a newer run published since this one started, and nothing needs doing then; "
    "if the repo branch was edited instead, start a new run (Re-run all jobs)"
)


def get_icon_url(module: str, theme: str | None) -> str:
    module_icon = f"src/{module.replace('.', '/')}/{ICON_FILE}"
    if (SOURCE_DIR / module_icon).exists():
        return f"{ICON_BASE_URL}/{module_icon}"

    if theme:
        theme_icon = f"lib-multisrc/{theme}/{ICON_FILE}"
        if (SOURCE_DIR / theme_icon).exists():
            return f"{ICON_BASE_URL}/{theme_icon}"

    return f"{ICON_BASE_URL}/core/src/main/{ICON_FILE}"


def build_extension(info: dict) -> index_pb2.Extension:
    """The index entry for a build, without its apk and jar urls"""
    return index_pb2.Extension(
        name=info["name"],
        packageName=info["packageName"],
        resources=index_pb2.Resources(
            iconUrl=get_icon_url(info["module"], info.get("theme")),
        ),
        extensionLib=info["extensionLib"],
        versionCode=info["versionCode"],
        versionName=info["versionName"],
        contentWarning=info["contentWarning"],
        sources=[
            index_pb2.Source(
                id=int(source["id"]),
                name=source["name"],
                language=source["lang"],
                homeUrl=source["baseUrl"],
                mirrorUrls=source.get("mirrorUrls", []),
            )
            for source in info["sources"]
        ],
    )


def read_text_or_none(path: Path) -> str | None:
    return path.read_text(encoding="utf-8") if path.exists() else None


def find_build_file(info_file: Path, kind: str) -> Path:
    file = next((info_file.parent / f"outputs/{kind}/release").glob(f"*.{kind}"), None)
    if file is None:
        raise FileNotFoundError(f"no release {kind} found under {info_file.parent}")
    return file


def get_release_tag(batch_index: int) -> str:
    return (
        f"{current_sha_short}-{batch_index}" if release_count > 1 else current_sha_short
    )


def create_release(tag: str):
    if run_gh(
        "release",
        "view",
        tag,
        "--repo",
        REPO_NAME,
        "--json",
        "tagName",
        success_errors=("release not found",),
    ):
        print(f"Release {tag} already exists")
        return

    print(f"Creating release {tag}")
    run_gh(
        "release",
        "create",
        tag,
        "--repo",
        REPO_NAME,
        "--draft",
        "--title",
        f"Repository Update {tag}",
        "--notes",
        f"Automated update from keiyoushi/extensions-source@{current_sha}",
    )


def publish_release(tag: str):
    print(f"Publishing release {tag}")
    run_gh("release", "edit", tag, "--repo", REPO_NAME, "--draft=false")


def get_release_assets(tag: str) -> dict[str, str]:
    release = json.loads(
        run_gh(
            "release",
            "view",
            tag,
            "--repo",
            REPO_NAME,
            "--json",
            "assets",
        )
    )
    return {
        asset["name"]: (asset.get("digest") or "").removeprefix("sha256:")
        for asset in release["assets"]
    }


def upload_assets(tag: str, files: list[Path]):
    if not files:
        return

    existing_assets = get_release_assets(tag)
    files_to_upload = [
        file
        for file in files
        if existing_assets.get(file.name)
        != hashlib.sha256(file.read_bytes()).hexdigest()
    ]
    skipped = len(files) - len(files_to_upload)
    print(f"Uploading {len(files_to_upload)} assets to {tag}, skipping {skipped}")

    for i in range(0, len(files_to_upload), UPLOAD_CHUNK_SIZE):
        chunk = files_to_upload[i : i + UPLOAD_CHUNK_SIZE]
        if i:
            time.sleep(UPLOAD_CHUNK_INTERVAL)
        print(f"  assets {i + 1}-{i + len(chunk)} of {len(files_to_upload)}")
        run_gh(
            "release",
            "upload",
            tag,
            *[str(f) for f in chunk],
            "--repo",
            REPO_NAME,
            "--clobber",
        )
    publish_release(tag)


# Package suffixes of the modules this run rebuilt or deleted: their published entries are replaced
# by the builds, or dropped when there is none.
to_delete: list[str] = json.loads(sys.argv[1])
current_sha = sys.argv[2]
current_sha_short = current_sha[:7]
# Every module was rebuilt, so every published entry without a build is dropped: that includes
# modules deleted from the source tree, which a diff against the empty tree can't see.
full_rebuild = sys.argv[3] == "true"
# Package names that only PRs labelled to skip version bumps changed (see find-skip-bump.py): they
# keep their published entry and apk. New packages are still published.
skip_bump: set[str] = set(json.loads(sys.argv[4]))
# The versions.json the build jobs were given, with the source-commit prepare read next to it
# (see prepare in build_push.yml)
build_versions_path = Path(sys.argv[5])
build_source_commit_path = build_versions_path.with_name("source-commit")

remote_proto = index_pb2.Index()
remote_proto.ParseFromString(gzip.decompress(REPO_DIR.joinpath("index.pb").read_bytes()))
remote_extensions = {
    ext.packageName: ext for ext in remote_proto.extensionList.extensions
}

ledger = Ledger.load(build_versions_path)
if Ledger.load(VERSIONS_PATH) != ledger or read_text_or_none(SOURCE_COMMIT_PATH) != read_text_or_none(
    build_source_commit_path
):
    raise RuntimeError(f"The repo branch changed after prepare read it: {STALE_RUN_HINT}")
if behind := ledger.behind({name: ext.versionCode for name, ext in remote_extensions.items()}):
    raise RuntimeError(f"versions.json is behind the published index for {behind}")

replaced = {EXTENSION_PREFIX + suffix for suffix in to_delete}
extensions = {} if full_rebuild else {
    name: ext for name, ext in remote_extensions.items() if name not in replaced
}
# Builds that get a new version, with their apk and jar
changed_extensions: list[tuple[index_pb2.Extension, Path, Path]] = []
built: set[str] = set()

for info_file in ARTIFACTS_DIR.glob("**/keiyoushi-source-info.json"):
    info = json.loads(info_file.read_text(encoding="utf-8"))
    package_name = info["packageName"]
    apk = find_build_file(info_file, "apk")
    jar = find_build_file(info_file, "jar")
    if package_name in built:
        raise RuntimeError(f"{package_name}: built by more than one module")
    if package_name in extensions:
        raise RuntimeError(f"{package_name}: built, but missing from the packages this run replaces")
    built.add(package_name)

    remote_ext = remote_extensions.get(package_name)
    if remote_ext is not None and package_name in skip_bump:
        ext = index_pb2.Extension()
        ext.CopyFrom(remote_ext)
        ext.resources.iconUrl = get_icon_url(info["module"], info.get("theme"))
    # Content hashes leave out the version and signature (see ComputeContentHashTask)
    elif remote_ext is not None and ledger.is_published(package_name, info["contentHash"]):
        ext = build_extension(info)
        ext.versionCode = remote_ext.versionCode
        ext.versionName = remote_ext.versionName
        ext.resources.apkUrl = remote_ext.resources.apkUrl
        ext.resources.jarUrl = remote_ext.resources.jarUrl
    else:
        published = ledger.get(package_name)
        if published is not None and info["versionCode"] <= published.version_code:
            raise RuntimeError(
                f"{package_name}: built as {info['versionCode']}, not above the published "
                f"{published.version_code}: {STALE_RUN_HINT}"
            )
        ledger.publish(package_name, info["versionCode"], info["contentHash"], info["name"])
        ext = build_extension(info)
        changed_extensions.append((ext, apk, jar))

    extensions[package_name] = ext

changed_extensions.sort(key=lambda item: item[0].packageName)

# Even batches of at most ASSET_LIMIT extensions, one release each
release_count = math.ceil(len(changed_extensions) / ASSET_LIMIT)
batch_size = math.ceil(len(changed_extensions) / release_count) if release_count else 1
batches = [changed_extensions[i : i + batch_size] for i in range(0, len(changed_extensions), batch_size)]

for batch_index, batch in enumerate(batches):
    tag = get_release_tag(batch_index)
    for ext, apk, jar in batch:
        ext.resources.apkUrl = f"{RELEASE_BASE_URL}/{tag}/{apk.name}"
        ext.resources.jarUrl = f"{RELEASE_BASE_URL}/{tag}/{jar.name}"

today = datetime.now(UTC).date().isoformat()
for package_name in remote_extensions.keys() - extensions.keys():
    ledger.remove(package_name, today)

final_extensions = sorted(extensions.values(), key=lambda ext: ext.packageName)

index = index_pb2.Index(
    name="Keiyoushi",
    badgeLabel="KEI",
    signingKey="9add655a78e96c4ec7a53ef89dccb557cb5d767489fac5e785d671a5a75d4da2",
    contact=index_pb2.Contact(
        website="https://keiyoushi.github.io",
        discord="https://discord.gg/3FbCpdKbdY",
    ),
    extensionList=index_pb2.ExtensionList(extensions=final_extensions),
    iconUrl="https://keiyoushi.github.io/android-chrome-192x192.png",
)

with REPO_DIR.joinpath("index.json").open("w", encoding="utf-8") as f:
    f.write(
        json_format.MessageToJson(
            index,
            always_print_fields_with_no_presence=False,
            preserving_proto_field_name=True,
        )
    )

with REPO_DIR.joinpath("index.pb").open("wb") as f:
    f.write(gzip.compress(index.SerializeToString(deterministic=True), mtime=0))

ledger.save(VERSIONS_PATH)
SOURCE_COMMIT_PATH.write_text(f"{current_sha}\n", encoding="utf-8")

with REPO_DIR.joinpath("index.html").open("w", encoding="utf-8") as f:
    f.write(
        '<!DOCTYPE html>\n<html>\n<head>\n<meta charset="UTF-8">\n<title>apks</title>\n</head>\n<body>\n<pre>\n'
    )
    for ext in final_extensions:
        apk_escaped = html.escape(ext.resources.apkUrl)
        name_escaped = html.escape(f"Tachiyomi: {ext.name}")
        f.write(f'<a href="{apk_escaped}">{name_escaped}</a>\n')
    f.write("</pre>\n</body>\n</html>\n")

# --- Upload assets as release ---
for batch_index, batch in enumerate(batches):
    tag = get_release_tag(batch_index)
    create_release(tag)
    upload_assets(tag, [file for _, apk, jar in batch for file in (apk, jar)])
