# Extension module

## Setting up a new Gradle module

Each extension should reside in `src/<lang>/<mysourcename>`. Use `all` as `<lang>` if your target
source supports multiple languages or if it could support multiple sources.

The `<lang>` used in the folder inside `src` should be the major `language` part. For example, if
you will be creating a `pt-BR` source, use `<lang>` in the directory path as `pt` only (`src/pt/mysource`).
In the `source {}` block in `build.gradle.kts`, set `lang = "pt-BR"` to specify the full locale string.
Do NOT declare or override `lang` in the source class itself, as it is owned by the DSL/codegen and
doing so will throw a fatal KSP compiler error.

### Using ext-bootstrap.py

Instead of setting this up by hand, you can use the `ext-bootstrap.py` script to scaffold a new
extension module automatically:

```console
$ python ext-bootstrap.py -n "My Source" -l en -u https://mysource.com
```

This creates `src/<lang>/<mysourcename>/build.gradle.kts` along with the extension's package
directory and a starter source class. New (non-multisrc) sources are scaffolded extending
`KeiSource`; sources based on an existing multisrc theme (`-m`) extend that theme's base class.

Available options:

| Flag                         | Description                                                              |
|------------------------------|--------------------------------------------------------------------------|
| `-n`, `--extname`            | Extension name                                                           |
| `-l`, `--lang`, `--language` | Extension language (2- or 3-letter ISO code, or `all`)                   |
| `-u`, `--baseurl`            | Extension base URL (must be `https://`)                                  |
| `--source-name`              | Source name (defaults to `--extname`)                                    |
| `-c`, `--content-warning`    | `SAFE`, `MIXED`, or `NSFW` (default: `SAFE`)                             |
| `-m`, `--multisrc`           | Name of an existing multisrc theme to base the source on                 |
| `--path`                     | Path to the extension repo directory (defaults to the current directory) |

For example, to scaffold a source based on the `madara` multisrc theme:

```console
$ python ext-bootstrap.py -n "My Source" -l en -u https://mysource.com -m madara
```

### Extension file structure

The simplest extension structure looks like this:

```console
$ tree src/<lang>/<mysourcename>/
src/<lang>/<mysourcename>/
├── build.gradle.kts
├── res
│   ├── mipmap-hdpi
│   │   └── ic_launcher.png
│   ├── mipmap-mdpi
│   │   └── ic_launcher.png
│   ├── mipmap-xhdpi
│   │   └── ic_launcher.png
│   ├── mipmap-xxhdpi
│   │   └── ic_launcher.png
│   └── mipmap-xxxhdpi
│       └── ic_launcher.png
└── src
    └── eu
        └── kanade
            └── tachiyomi
                └── extension
                    └── <lang>
                        └── <mysourcename>
                            ├── <MySourceName>.kt
                            ├── <Dto>.kt (optional)
                            └── <Filters>.kt (optional)

```

Generate the `ic_launcher.png` icons with the [Icon Generator](https://as280093.github.io/AndroidAssetStudio/icons-launcher.html),
shape Square (rounded corners, like every other extension), and delete the generated `web_hi_res_512.png`.
`KeiIconShape`, `KeiIconSize` and `KeiLeftoverHiResIcon` check the result.

`<lang>` should be an ISO 639-1 compliant language code (two letters or `all`). `<mysourcename>`
should be adapted from the site name, and can only contain lowercase ASCII letters and digits.
Your extension code must be placed in the package `eu.kanade.tachiyomi.extension.<lang>.<mysourcename>`.

> [!TIP]
> Additional files in the extension package (like `Dto.kt`, `Filters.kt`)
> should NOT repeat the extension name (e.g. use `Dto.kt` instead of `MySourceNameDto.kt`).
> Note: While older extensions might use the repeated name pattern, avoiding it is a newly enforced convention to maintain consistency across the repository.

### build.gradle.kts

Extensions' `build.gradle.kts` should look like this:

```kotlin
import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Example" // Replace with your actual source name
    versionCode = 0
    contentWarning = ContentWarning.NSFW // Options: ContentWarning.SAFE, ContentWarning.MIXED, ContentWarning.NSFW

    source {
        name = "Example" // Optional, defaults to the top-level name
        lang = "en"
        baseUrl = "https://example.com"
    }
}
```

At least one `source {}` block is required for every extension.

| Field            | Description                                                                                                                                                                                                                               |
|------------------|-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `name`           | The name of the extension. Should be romanized if site name is not in English.                                                                                                                                                            |
| `versionCode`    | The extension version code. New extensions start at `0`. A PR that changes an extension must leave its final version code at the one on `main` + 1, however many commits the PR has; see [Versioning](../CONTRIBUTING.md#versioning).                       |
| `contentWarning` | Content safety classification. Must be set explicitly to one of `ContentWarning.SAFE`, `ContentWarning.MIXED`, or `ContentWarning.NSFW`.                                                                                                  |
| `theme`          | Name of a multi-source theme from `lib-multisrc/` to inherit from (e.g. `"madara"`). When set, the extension's version code is `theme.baseVersionCode + versionCode`.                                                                     |
| `pkgName`        | Overrides the application ID suffix (defaults to `<lang>.<source dir>` derived from the module path). Only needed when moving a module to a different directory - see [Moving a source to a different directory](#moving-a-source-to-a-different-directory). |
| `migratorClass`  | Class whose migrators move library entries into the extension's sources. Optional; see [Migrating library entries](#migrating-library-entries). |
| `source {}`      | Declares one source (or multiple, for multi-language or multi-mirror extensions) using KSP code generation. This block is mandatory. See [Source declaration](../CONTRIBUTING.md#source-declaration).                                                       |
| `deeplink {}`    | Declares a URL deeplink intent filter. See [URL intent filter](#url-intent-filter).                                                                                                                                                       |

The extension's version name is generated automatically by concatenating the extension library version (`1.6`) and the calculated version code.
With the example used above, the version would be `1.6.0`.

### Declare sources in build.gradle.kts

Add one or more `source {}` blocks inside `keiyoushi {}`:

```kotlin
keiyoushi {
    name = "My Source"
    versionCode = 0
    contentWarning = ContentWarning.SAFE

    source {
        lang = "en"
        baseUrl = "https://example.com"
    }
}
```

| Field         | Description                                                                                                                                                                                                                                                                                                                                              |
|---------------|----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `name`        | The source name shown in the app. Optional; defaults to the top-level extension `name`.                                                                                                                                                                                                                                                                  |
| `lang`        | ISO 639-1 language code. Required.                                                                                                                                                                                                                                                                                                                       |
| `baseUrl`     | The source's base URL. See [baseUrl modes](#baseurl-modes) below.                                                                                                                                                                                                                                                                                        |
| `id`          | Explicit source ID. Optional; auto-computed from `name + lang + versionId` if omitted. Set this explicitly in the `source {}` block (never in the source class) when renaming a source to preserve users' libraries.                                                                                                    |
| `versionId`   | Integer used as a seed for auto-computing `id`. Defaults to `1`. Only bump this if the source's URL structure fundamentally changes and old entries can no longer be redirected.                                                                                                                                                                         |

A source class may compute `name` and/or `baseUrl` itself by declaring `override val name` / `override val baseUrl`; codegen detects the override and skips generating that property (the DSL value is then used only for metadata such as the repo index and deeplink hosts). **This is discouraged** — prefer letting the DSL own `name` and `baseUrl`, and only override them in the source class when you have a very specific reason. `baseUrl` may only be overridden when the DSL declares a plain static `baseUrl` — the `mirrors`/`custom` modes generate preference infrastructure and cannot be hand-overridden. `id` and `lang` are strictly owned by the DSL/codegen; overriding them in the source class throws a fatal KSP compiler error.

### baseUrl modes

The `baseUrl` field inside `source {}` supports three modes:

**Static** (single URL, no preferences UI):

```kotlin
source {
    lang = "en"
    baseUrl = "https://example.com"
}
```

**Mirrors** (user picks a mirror from a list - preference UI is generated automatically):

```kotlin
source {
    lang = "en"
    baseUrl {
        mirrors(
            "https://example.com",
            "https://mirror1.com",
            "https://mirror2.com",
        )
    }
}
```

The first url is the default; each mirror's host is shown in the picker. To show custom labels instead, pass `"label" to "url"` pairs — either all urls are naked or all are labeled, not a mix:

```kotlin
baseUrl {
    mirrors(
        "Main" to "https://example.com",
        "Mirror" to "https://mirror1.com",
    )
}
```

The extension automatically implements `ConfigurableSource` and adds a "Preferred mirror" `ListPreference` to the settings screen. You do not need to write any `SharedPreferences` code or add `setupPreferenceScreen`. If your class already implements `ConfigurableSource`, `super.setupPreferenceScreen(screen)` is called so your own preferences are preserved.

**Custom URL** (user can enter any URL - preference UI with validation is generated automatically):

```kotlin
source {
    lang = "en"
    baseUrl {
        custom("https://example.com")
    }
}
```

Like `mirrors`, the extension automatically implements `ConfigurableSource` and adds a validated "Custom base URL" `EditTextPreference`. The default URL is restored automatically if the hardcoded default changes in a future update.

Sites that move domains and publish where they are can update either mode at runtime. Override `fetchBaseUrls` to return the current URL, or every mirror in the site's order:

```kotlin
override suspend fun fetchBaseUrls(client: OkHttpClient): List<String> =
    client.get("https://hub.example.org/", Fetch.DOCUMENT).asJsoup()
        .select("a.mirror")
        .map { it.absUrl("href") }
```

The lookup runs once per source per app launch, before the first request, and uses the `client` it is given. Requests for the old URL move to the new one; a failed lookup keeps the current URLs. With `mirrors`, the URLs replace the mirror list; the picker is hidden when only one is left. With `custom`, the first URL replaces the custom URL and becomes its default. Changing the DSL URLs in an update clears the fetched ones.

> [!IMPORTANT]
> When using `mirrors(...)` or `custom(...)`, **do not** implement mirror/URL selection manually in your class using `SharedPreferences` or a `ListPreference` - the generated code handles it. Doing both will create duplicate preferences.

### Multiple sources from one class

To expose multiple sources (previously done with `SourceFactory`), add multiple `source {}` blocks. Each block generates an anonymous inner class that subclasses your `@Source` class:

```kotlin
keiyoushi {
    name = "Example"
    versionCode = 0
    contentWarning = ContentWarning.SAFE

    source {
        name = "Example EN"
        lang = "en"
        baseUrl = "https://en.example.com"
    }

    source {
        name = "Example JP"
        lang = "ja"
        baseUrl = "https://jp.example.com"
    }
}
```

The generated `keiyoushi.source.Generated` class implements `SourceFactory` automatically. You do not need to implement `SourceFactory` yourself.

### URL intent filter

Extensions can handle URLs from browsers or other apps by declaring deeplinks in `build.gradle.kts`. When a matching URL is opened on the device, Mihon launches and receives the URL as a search query.

Add one or more `deeplink {}` blocks inside the `keiyoushi {}` block:

```kotlin
keiyoushi {
    name = "My Source"
    // ...

    deeplink {
        host("example.com")
        path("/manga/..*")
        path("/chapter/..*")
    }
}
```

| DSL call              | Description                                                                                                                                                                                                                                                                  |
|-----------------------|------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `host("example.com")` | A hostname to match. Call multiple times to register multiple hosts. If omitted, the host is derived from `baseUrl` automatically.                                                                                                                                           |
| `path("/manga/..*")`  | A path pattern in Android [`pathPattern`](https://developer.android.com/guide/topics/manifest/data-element#path) syntax. Call multiple times to match multiple paths. At least one `path()` call is required; a `deeplink {}` block with no paths produces no intent filter. |

In a `pathPattern`, `.*` stops at the first occurrence of the character that follows it and never backtracks, so
`/..*-chapter-..*` misses every title with a hyphen. Match a fixed prefix such as `/manga/..*`, or `/..*`, and sort
the links out in `getMangaByUrl`.

Multiple `deeplink {}` blocks create independent intent filters, which is useful when different hosts or path groups must be handled separately:

```kotlin
deeplink {
    host("example.com")
    path("/manga/..*")
}

deeplink {
    host("cdn.example.com")
    path("/images/..*")
}
```

No `AndroidManifest.xml` or `UrlActivity.kt` is needed; they are generated and provided automatically by the build system.

If the extension uses a theme (via `theme = "<theme_name>"`), deeplinks defined in the theme's `build.gradle.kts` are automatically merged, so individual extensions using that theme do not need to repeat shared URL patterns.

Once deeplinks are declared, implement URL handling. When a deeplink is opened on the device, the app fires a
search with the full URL as the query.

On `KeiSource`, simply implement `getMangaByUrl`, returning the full details so the app doesn't fetch them again:

```kotlin
import keiyoushi.source.model.SManga
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
    if (url.host != baseUrl.toHttpUrl().host) return null
    val id = url.pathSegments.getOrNull(1) ?: return null
    return getMangaUpdate(SManga(url = id, title = ""), emptyList(), fetchDetails = true, fetchChapters = false).manga()
}
```

`KeiSource.getSearchManga` automatically detects when the query is a URL and invokes `getMangaByUrl(url)` without executing keyword search logic.

To test whether the URL intent filter is working as expected, use the `adb` command below:

```bash
adb shell am start -d "<your-link>" -a android.intent.action.VIEW
```

### Renaming existing sources

If existing sources change their names on the website, you must explicitly set the `id` to the previous value to reflect these changes correctly. Otherwise, it will change based on the new `name` value, forcing users to re-migrate to the source.

To get the current `id` value before a name change, search the source name in the [repository JSON file](https://github.com/keiyoushi/extensions/blob/repo/index.json)
under the `sources` attribute of the extension.

Set `id` directly in the `source {}` block in `build.gradle.kts` (never override `id` in your source class, as doing so throws a fatal KSP compiler error):

```kotlin
source {
    name = "New Name"  // or lang = "xx" if lang is what changed
    lang = "en"
    baseUrl = "https://example.com"
    id = 1234567890123456789L // Replace with the actual old source ID
}
```

The class name and the `name` property in the `source {}` block can then be changed. Also, update the extension name and class name in the individual Gradle file.

> [!IMPORTANT]
> The package name **must** remain the same (even if it uses the old name); otherwise, users will not
> receive the extension update when published in the repository.

The `id` also must be explicitly set to the old value in the `source {}` block if you change the `lang` property.

> [!NOTE]
> If the source has also changed its theme, you can simply change
> the `name` property in the `source {}` block in the Gradle file. By doing so,
> a new `id` is generated and users will be forced to migrate.

#### Moving a source to a different directory

The application ID is derived from the module path (`src/<lang>/<name>` becomes
`eu.kanade.tachiyomi.extension.<lang>.<name>`). When moving a source to a different directory
(e.g. `en` to `all`, or a rename of the module directory), set `pkgName` in the new
module's `build.gradle.kts` to the old path-derived suffix so the package name stays the same:

```kotlin
keiyoushi {
    name = "New Name"
    pkgName = "en.oldname" // <old lang>.<old dir name>
    // ...
}
```

The published APK keeps its old package name and file name, so users receive the move as a
regular update instead of having to uninstall and reinstall. The Kotlin `package` declarations
of the source code don't participate in the published identity - the entry point is generated
at the fixed location `keiyoushi.source.Generated` - so they may be updated to match the new
directory or left as-is. A PR check (`.github/scripts/audit-packages.py`) fails the build if
two modules would produce the same application ID.

### Migrating library entries

When a source replaces another one, or its stored URLs change, a migrator moves the users' library entries over with
their read chapters, categories and trackers. Apps without tachiyomix 1.7 ignore it.

Implement `SourceMigrators` and return every migrator the extension ever had:

```kotlin
class Migrators : SourceMigrators {
    override fun invoke() = listOf(FromOldSource())
}

class FromOldSource : SourceMigrator() {
    override val version = 1
    override val sourceId = 1234567890123456789L // This extension's source
    override val fromSourceIds = setOf(987654321098765432L) // The source it replaces

    override suspend fun migrateEntries(entries: List<Entry>) = entries.map { entry ->
        if (entry.sourceId == sourceId) null else entry.manga
    }
}
```

`SourceMigrators` is `eu.kanade.tachiyomi.source.SourceMigrators` and `SourceMigrator` is `keiyoushi.source.SourceMigrator`.
Then name the class in `build.gradle.kts`, starting with a dot if it is in the extension's package:

```kotlin
keiyoushi {
    migratorClass = ".Migrators"
    // ...
}
```

- The app also offers the source's own entries, so return `null` for those that need no change.
- Never change a published migrator: entries that went through it don't go through it again. Add one with a higher
  `version` instead.
- The app doesn't move entries out of a source whose extension is still installed.
- Take the old source's id from the [repository JSON file](https://github.com/keiyoushi/extensions/blob/repo/index.json)
  before removing its extension.
