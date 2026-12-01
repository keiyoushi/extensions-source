# Contributing

This guide provides instructions and tips on creating a new Keiyoushi extension. Please **read
it carefully** if you are a new contributor or lack experience with the required languages
and knowledge.

This guide is not definitive and is updated over time. If you find any issues, feel
free to report them through a [Meta Issue](https://github.com/keiyoushi/extensions-source/issues/new?assignees=&labels=Meta+request&template=06_request_meta.yml)
or fix them directly by submitting a Pull Request.

## Table of Contents

- [Contributing](#contributing)
  - [Table of Contents](#table-of-contents)
  - [Prerequisites](#prerequisites)
    - [Tools](#tools)
    - [Cloning the repository](#cloning-the-repository)
  - [Getting help](#getting-help)
  - [Writing an extension](#writing-an-extension)
    - [Setting up a new Gradle module](#setting-up-a-new-gradle-module)
      - [Using ext-bootstrap.py](#using-ext-bootstrappy)
    - [Loading a subset of Gradle modules](#loading-a-subset-of-gradle-modules)
      - [Extension file structure](#extension-file-structure)
      - [build.gradle.kts](#buildgradlekts)
    - [Source declaration](#source-declaration)
      - [Annotate your source class](#annotate-your-source-class)
      - [Declare sources in build.gradle.kts](#declare-sources-in-buildgradlekts)
      - [baseUrl modes](#baseurl-modes)
      - [Multiple sources from one class](#multiple-sources-from-one-class)
    - [Core dependencies](#core-dependencies)
      - [Extension API](#extension-api)
      - [lib tools](#lib-tools)
      - [Available libs](#available-libs)
      - [Adding a lib dependency](#adding-a-lib-dependency)
      - [Creating a new lib](#creating-a-new-lib)
      - [Keiyoushi Runtime](#keiyoushi-runtime)
      - [keiyoushi.utils (core utilities)](#keiyoushiutils-core-utilities)
        - [JSON parsing - `parseAs`](#json-parsing---parseas)
        - [JSON serialization - `toJsonString` / `toJsonRequestBody` / `toJsonElement`](#json-serialization---tojsonstring--tojsonrequestbody--tojsonelement)
        - [JSON models (DTOs) and serialization](#json-models-dtos-and-serialization)
        - [Protobuf parsing and serialization - `parseAsProto` / `toRequestBodyProto`](#protobuf-parsing-and-serialization---parseasproto--torequestbodyproto)
        - [Date parsing - `tryParse` helpers](#date-parsing---tryparse-helpers)
        - [HTTP requests - `OkHttpClient.get` / `post` / `put` / `head`](#http-requests---okhttpclientget--post--put--head)
        - [Rate limiting - `rateLimit`](#rate-limiting---ratelimit)
        - [Custom cookies - `addCookie`](#custom-cookies---addcookie)
        - [WebView execution - `runWebView` / `getLocalStorage`](#webview-execution---runwebview--getlocalstorage)
        - [Filter helpers - `firstInstance` / `firstInstanceOrNull`](#filter-helpers---firstinstance--firstinstanceornull)
        - [SharedPreferences - `getPreferences` / `getPreferencesLazy`](#sharedpreferences---getpreferences--getpreferenceslazy)
        - [Next.js data extraction - `extractNextJs` / `extractNextJsRsc`](#nextjs-data-extraction---extractnextjs--extractnextjsrsc)
        - [Extracting URLs - `setUrlWithoutDomain` + `absUrl`](#extracting-urls---seturlwithoutdomain--absurl)
        - [GraphQL Requests - `graphQLBody` / `parseGraphQLAs`](#graphql-requests---graphqlbody--parsegraphqlas)
        - [GraphQL GET requests - `graphQLGet`](#graphql-get-requests---graphqlget)
        - [JsonElement accessor helpers](#jsonelement-accessor-helpers)
        - [ZIP streaming - `zipDirectory` / `readZipEntry`](#zip-streaming---zipdirectory--readzipentry)
        - [Jsoup helpers - `asJsoup` / `attrOrNull` / `textOrNull`](#jsoup-helpers---asjsoup--attrornull--textornull)
        - [Description builder - `MarkdownDescription` / `toMarkdown` / `escapeMarkdown` / `ratingStars`](#description-builder---markdowndescription--tomarkdown--escapemarkdown--ratingstars)
        - [Cryptography - `decodeHex` / `rc4` / AES helpers](#cryptography---decodehex--rc4--aes-helpers)
        - [Binary endian helpers](#binary-endian-helpers)
        - [Decompression - `Inflater.inflate`](#decompression---inflaterinflate)
        - [SeedRandom - seeded pseudo-random generator](#seedrandom---seeded-pseudo-random-generator)
      - [Additional dependencies](#additional-dependencies)
    - [Extension main class](#extension-main-class)
      - [KeiSource](#keisource)
      - [Main class key variables](#main-class-key-variables)
    - [HTML and Image Processing](#html-and-image-processing)
    - [Extension call flow](#extension-call-flow)
      - [Popular Manga](#popular-manga)
      - [Latest Manga](#latest-manga)
      - [Manga Search](#manga-search)
        - [Filters](#filters)
      - [Manga Details](#manga-details)
      - [Chapter](#chapter)
      - [Chapter Pages](#chapter-pages)
    - [Misc notes](#misc-notes)
    - [Advanced Extension features](#advanced-extension-features)
      - [Extension logic and app features](#extension-logic-and-app-features)
      - [Configurable Sources and Preferences](#configurable-sources-and-preferences)
      - [URL intent filter](#url-intent-filter)
      - [Update strategy](#update-strategy)
      - [Renaming existing sources](#renaming-existing-sources)
        - [Moving a source to a different directory](#moving-a-source-to-a-different-directory)
  - [Multi-source themes](#multi-source-themes)
    - [Creating a new theme](#creating-a-new-theme)
      - [Theme directory structure](#theme-directory-structure)
      - [Theme build.gradle.kts](#theme-buildgradlekts)
      - [Theme main class](#theme-main-class)
    - [Using a Theme](#using-a-theme)
  - [Running](#running)
  - [Debugging](#debugging)
    - [Android Debugger](#android-debugger)
    - [Logs](#logs)
    - [Inspecting network calls](#inspecting-network-calls)
    - [Using external network inspecting tools](#using-external-network-inspecting-tools)
      - [Set up your proxy server](#set-up-your-proxy-server)
      - [OkHttp proxy setup](#okhttp-proxy-setup)
  - [Building](#building)
  - [Submitting the changes](#submitting-the-changes)
    - [Pull Request checklist](#pull-request-checklist)

## Prerequisites

Before you start, please note that the ability to use following technologies is **required** and
that existing contributors will not actively teach these to you.

- Basic [Android development](https://developer.android.com/)
- [Kotlin](https://kotlinlang.org/)
- Java Development Kit (JDK) 17 or higher (required by the Gradle build system and Android Gradle Plugin)
- Web scraping
  - [HTML](https://developer.mozilla.org/en-US/docs/Web/HTML)
  - [CSS selectors](https://developer.mozilla.org/en-US/docs/Web/CSS/CSS_Selectors)
  - [OkHttp](https://square.github.io/okhttp/)
  - [JSoup](https://jsoup.org/)

### Tools

- [Android Studio](https://developer.android.com/studio)
- [Java Development Kit (JDK) 17+](https://adoptium.net/)
- Emulator or phone with developer options enabled and a recent version of Mihon installed
- [Icon Generator](https://as280093.github.io/AndroidAssetStudio/icons-launcher.html)
- [Try jsoup](https://try.jsoup.org/)

### Cloning the repository

Some alternative steps can be followed to skip unrelated sources, which will make it faster to pull,
navigate and build. This will also reduce disk usage and network traffic.

**Due to the large size of this repository, it is highly recommended to do a partial clone to save network traffic and disk space.**

<details><summary>Steps</summary>

1. Do a partial clone.

   ```bash
   git clone --filter=blob:none --sparse <fork-repo-url>
   cd extensions-source/
   ```

2. Configure sparse checkout.

   There are two modes of pattern matching. The default is cone mode.
   Cone mode enables significantly faster pattern matching for big monorepos
   and the sparse index feature to make Git commands more responsive.
   In this mode, you can only filter by file path, which is less flexible
   and might require more work when the project structure changes.

   Cone mode is the recommended standard for pattern matching and responsiveness. Using non-cone mode is deprecated and discouraged.

   ```bash
   git sparse-checkout set --cone --sparse-index
   # add project folders
   git sparse-checkout add common compiler core gradle lib lib-multisrc
   # add a single source
   git sparse-checkout add src/<lang>/<source>
   ```

   To remove a source, open `.git/info/sparse-checkout` and delete the exact
   lines you typed when adding it. Don't touch the other auto-generated lines
   unless you fully understand how cone mode works, or you might break it.

   ### Non-cone mode (Deprecated/Discouraged)

   Using non-cone mode is deprecated and not recommended. If you still need it, follow these steps:

   ```bash
   # enable sparse checkout
   git sparse-checkout set --no-cone
   # edit sparse checkout filter
   vim .git/info/sparse-checkout
   # alternatively, if you have VS Code installed
   code .git/info/sparse-checkout
   ```

   Here's an example:

   ```bash
   /*
   !/src/*
   !/lib-multisrc/*
   # allow a single source
   /src/<lang>/<source>
   # allow a multisrc theme
   /lib-multisrc/<source>
   # or type the source name directly
   <source>
   ```

   Explanation: the rules are like `gitignore`. We first exclude all sources
   while retaining project folders, then add the needed sources back manually.

3. Configure remotes.

   ```bash
   # add upstream
   git remote add upstream <keiyoushi-repo-url>
   # optionally disable push to upstream
   git remote set-url --push upstream no_pushing
   # optionally fetch main only (ignore all other branches)
   git config remote.upstream.fetch "+refs/heads/main:refs/remotes/upstream/main"
   # update remotes
   git remote update
   # track main of upstream instead of fork
   git branch main -u upstream/main
   ```

4. Useful configurations. (optional)

   ```bash
   # prune obsolete remote branches on fetch
   git config remote.origin.prune true
   # fast-forward only when pulling main branch
   git config pull.ff only
   # Add an alias to sync main branch without fetching useless blobs.
   # If you run `git pull` to fast-forward in a blobless clone like this,
   # all blobs (files) in the new commits are still fetched regardless of
   # sparse rules, which makes the local repo accumulate unused files.
   # Use `git sync-main` to avoid this. Be careful if you have changes
   # on main branch, which is bad practice.
   git config alias.sync-main '!git switch main && git fetch upstream && git reset --keep FETCH_HEAD'
   ```

5. Later, if you change the sparse checkout filter, run `git sparse-checkout reapply`.

Read more on
[Git's object model](https://github.blog/2020-12-17-commits-are-snapshots-not-diffs/),
[partial clone](https://github.blog/2020-12-21-get-up-to-speed-with-partial-clone-and-shallow-clone/),
[sparse checkout](https://github.blog/2020-01-17-bring-your-monorepo-down-to-size-with-sparse-checkout/),
[sparse index](https://github.blog/2021-11-10-make-your-monorepo-feel-small-with-gits-sparse-index/),
and [negative refspecs](https://github.blog/2020-10-19-git-2-29-released/#user-content-negative-refspecs).

</details>

## Getting help

- Join [the Discord server](https://discord.gg/3FbCpdKbdY) for online help and to ask questions during
  development. Please ask questions in the `#programming` channel.
- There are features and tricks not explored in this document; refer to existing
  extension code for examples.

## Writing an extension

The quickest way to get started is by using the [ext-bootstrap.py](#using-ext-bootstrappy) script.
We also recommend reading through the code of a few existing extensions before beginning.

### Setting up a new Gradle module

Each extension should reside in `src/<lang>/<mysourcename>`. Use `all` as `<lang>` if your target
source supports multiple languages or if it could support multiple sources.

The `<lang>` used in the folder inside `src` should be the major `language` part. For example, if
you will be creating a `pt-BR` source, use `<lang>` in the directory path as `pt` only (`src/pt/mysource`).
In the `source {}` block in `build.gradle.kts`, set `lang = "pt-BR"` to specify the full locale string.
Do NOT declare or override `lang` in the source class itself, as it is owned by the DSL/codegen and
doing so will throw a fatal KSP compiler error.

#### Using ext-bootstrap.py

Instead of setting this up by hand, you can use the `ext-bootstrap.py` script to scaffold a new
extension module automatically:

```console
$ python ext-bootstrap.py -n "My Source" -l en -u https://mysource.com
```

This creates `src/<lang>/<mysourcename>/build.gradle.kts` along with the extension's package
directory and a starter source class. New (non-multisrc) sources are scaffolded extending
`KeiSource` with `libVersion = "1.6"`; sources based on an existing multisrc theme (`-m`) extend
that theme's base class and use its `libVersion`.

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

### Loading a subset of Gradle modules

By default, all individual and multisrc extensions are loaded for local development.
This may be inconvenient and can drastically slow down your system when working on a single extension.

To adjust which modules are loaded, make adjustments to the `settings.gradle.kts` file as needed. Comment out `loadAllIndividualExtensions()` and uncomment `loadIndividualExtension("<lang>", "<name>")` to specify the single extension you want to work on. This helps avoid loading unnecessary modules, making the build process more efficient and preventing your CPU from being overworked.

#### Extension file structure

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

`<lang>` should be an ISO 639-1 compliant language code (two letters or `all`). `<mysourcename>`
should be adapted from the site name, and can only contain lowercase ASCII letters and digits.
Your extension code must be placed in the package `eu.kanade.tachiyomi.extension.<lang>.<mysourcename>`.

> [!TIP]
> Additional files in the extension package (like `Dto.kt`, `Filters.kt`)
> should NOT repeat the extension name (e.g. use `Dto.kt` instead of `MySourceNameDto.kt`).
> Note: While older extensions might use the repeated name pattern, avoiding it is a newly enforced convention to maintain consistency across the repository.

#### build.gradle.kts

Extensions' `build.gradle.kts` should look like this:

```kotlin
import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Example" // Replace with your actual source name
    versionCode = 1
    contentWarning = ContentWarning.NSFW // Options: ContentWarning.SAFE, ContentWarning.MIXED, ContentWarning.NSFW
    libVersion = "1.6"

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
| `versionCode`    | The extension version code. This must be a positive integer and incremented with any change to the code. Do not bump for changes that do not affect users, such as changing a private function to a public function.                      |
| `contentWarning` | Content safety classification. Must be set explicitly to one of `ContentWarning.SAFE`, `ContentWarning.MIXED`, or `ContentWarning.NSFW`.                                                                                                  |
| `libVersion`     | The extension library version. Must be `"1.6"`; the source class must implement `KeiSource` (see [Extension main class](#extension-main-class)). |
| `theme`          | Name of a multi-source theme from `lib-multisrc/` to inherit from (e.g. `"madara"`). When set, the extension's version code is `theme.baseVersionCode + versionCode`.                                                                     |
| `pkgName`        | Overrides the application ID suffix (defaults to `<lang>.<source dir>` derived from the module path). Only needed when moving a module to a different directory - see [Moving a source to a different directory](#moving-a-source-to-a-different-directory). |
| `source {}`      | Declares one source (or multiple, for multi-language or multi-mirror extensions) using KSP code generation. This block is mandatory. See [Source declaration](#source-declaration).                                                       |
| `deeplink {}`    | Declares a URL deeplink intent filter. See [URL intent filter](#url-intent-filter).                                                                                                                                                       |

The extension's version name is generated automatically by concatenating `libVersion` and the calculated version code.
With the example used above, the version would be `1.6.1`.

### Source declaration

Sources are registered through `source {}` blocks in `build.gradle.kts`, combined with the `@Source` annotation on your source class. The build system uses KSP to generate an entry-point subclass (`keiyoushi.source.Generated`) that automatically injects `name`, `lang`, `id`, and `baseUrl`- you no longer need to declare them manually in Kotlin.

#### Annotate your source class

Add `@Source` to your main class and remove any manual declarations of `name`, `lang`, `id`, and `baseUrl`:

```kotlin
import keiyoushi.annotation.Source
import keiyoushi.source.KeiSource

@Source
abstract class MySource : KeiSource() {
    // name, lang, id, and baseUrl are injected automatically - do not declare them here.
    // All other overrides go here as normal.
}
```

Sources must extend `KeiSource` (with `libVersion = "1.6"`), never `HttpSource` directly; the build fails otherwise - see [Extension main class](#extension-main-class) for details.

#### Declare sources in build.gradle.kts

Add one or more `source {}` blocks inside `keiyoushi {}`:

```kotlin
keiyoushi {
    name = "My Source"
    versionCode = 1
    contentWarning = ContentWarning.SAFE
    libVersion = "1.6"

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

A source class may compute `name` and/or `baseUrl` itself by declaring `override val name` / `override val baseUrl`; codegen detects the override and skips generating that property (the DSL value is then used only for metadata such as the repo index and deeplink hosts). **This is discouraged** — prefer letting the DSL own `name` and `baseUrl`, and only override them in the source class when you have a very specific reason. `baseUrl` may only be overridden when the DSL declares a plain static `baseUrl` — the `mirrors`/`custom` modes generate preference infrastructure and cannot be hand-overridden. `id`, `lang`, and `versionId` are strictly owned by the DSL/codegen; overriding them in the source class throws a fatal KSP compiler error.

#### baseUrl modes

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

#### Multiple sources from one class

To expose multiple sources (previously done with `SourceFactory`), add multiple `source {}` blocks. Each block generates an anonymous inner class that subclasses your `@Source` class:

```kotlin
keiyoushi {
    name = "Example"
    versionCode = 1
    contentWarning = ContentWarning.SAFE
    libVersion = "1.6"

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

### Core dependencies

#### Extension API

Extensions rely on [extensions-lib](https://github.com/tachiyomiorg/extensions-lib), which provides
some interfaces and stubs from the [app](https://github.com/mihonapp/mihon) for compilation
purposes. The actual implementations can be found [in the Mihon source code](https://github.com/mihonapp/mihon/tree/main/app/src/main/java/eu/kanade/tachiyomi/source).
Referencing the actual implementation will help with understanding extensions' call flow.

The lib is the in-repo `stub/` module. Sources don't use its models directly: they build core's
`keiyoushi.source.model.SManga`, `SChapter`, `Page` and `MangasPage`, and `KeiSource` converts them to
and from the app's at its boundary.

##### Preview API

Members and types marked `@PreviewApi` in the stub are new API that apps add on their own schedule
(tachiyomix 1.7 members, open tachiyomix PRs, keiyoushi additions). An app without one fails a direct
use, so:

- **Model members** (`altTitles`, `sexualContent`, `rating`, chapter `contentAccess`, page
  `backgroundMusicUrl`, ...) are plain properties of core's models; set them like any other field. The
  conversion sets the app's member only when the app has it (`keiyoushi.source.model.AppSupport`),
  converts enum values by name and sealed cases one by one, so an app with an older set keeps its
  default instead of failing, and puts what the app can't show into the description
  (`fallbackDescription`). `describe { }` sets the rating, alt titles, trackers, external links and original
  language; it doesn't print them.
- **Members the app calls on the source**: override `language` as usual, and KeiSource's core-typed
  `getFullChapter(chapter)` and `getMigrationList()` (core's `keiyoushi.source.Migration`); an app
  without them never calls them.
- **Preview interfaces a source implements** (`ResolvableSource`): implement core's copy,
  `keiyoushi.source.ResolvableSource`. A member whose type differs from the app's has the suffix
  `Core` (`getResourceCore`). On an app with the interface the entry point creates the source as a
  generated `keiyoushi.source.<YourSource>$Preview` subclass implementing the app's interface through
  `ResolvableSourceToApp`; on other apps it is your class as before. A concrete `@Source` class doing
  this must be `open`; for a single abstract `@Source` class the entry point becomes a factory and the
  source class is `keiyoushi.source.GeneratedSource`. A concrete class's `$Preview` subclass has its own
  class name (KSP warns), so sources the app matches by class name (Komga, Kavita trackers; Komikku's
  delegated sources) shouldn't implement preview interfaces yet.
- **Preview objects** (`ImageDecoder`): core's copy, `keiyoushi.utils.ImageDecoder`, throws the
  documented `IOException` on an app without it; `lib/imagedecoder` tries it first.

The legacy `genre`, `chapter_number` and `scanlator` stay on core's models as deprecated aliases of
`genres`, `number` and `scanlators` (hand-written in `ModelExtras.kt`): set the new member; set the alias
as well only for text the app should show as it is (a site's own scanlator line), since apps without the
1.7 members show only that. An alias reads what the app sent until the source writes it, and only a
written alias goes back to the app.

Core's models, their conversions, `AppSupport` and the copies above are generated at build time from
the stub (`compiler/.../ModelProcessor.kt`, run by KSP on `:core`), so a new stub member needs no hand
edits; the by-hand part of the conversions (the legacy aliases, url and title, the description, the
lock mark on a locked chapter's name and statuses an app lacks) is in `LibConversions.kt`. The
processor fails on a `@PreviewApi` declaration it has no rule for. Lint (`KeiPreviewApi`) fails on any
direct use of a preview member or type outside such an override.

#### lib tools

The `lib/` directory contains reusable Gradle modules that solve common problems shared across
multiple extensions, such as image descrambling, JavaScript deobfuscation, and more. Before
implementing something from scratch, check whether an existing lib already covers your
use case. Each lib is self-documented via KDoc comments in its Kotlin source files.

#### Available libs

| Module                                                                                                    | Description                                                                             |
|-----------------------------------------------------------------------------------------------------------|-----------------------------------------------------------------------------------------|
| [`lib-aessiv`](https://github.com/keiyoushi/extensions-source/tree/main/lib/aessiv)                       | AES-SIV (RFC 5297) and AES-GCM-SIV (RFC 8452) AEAD decryption                           |
| [`lib-cronet`](https://github.com/keiyoushi/extensions-source/tree/main/lib/cronet)                       | Sends requests through the device's Cronet, for Chrome's TLS and HTTP/2                 |
| [`lib-dataimage`](https://github.com/keiyoushi/extensions-source/tree/main/lib/dataimage)                 | Decodes base64 `data:image` strings into mock URLs that OkHttp can handle               |
| [`lib-e4p`](https://github.com/keiyoushi/extensions-source/tree/main/lib/e4p)                             | Decodes and decrypts E4P-format manga page archives (TIFF/XEBP)                         |
| [`lib-ece`](https://github.com/keiyoushi/extensions-source/tree/main/lib/ece)                             | RFC 8188 `aes128gcm` decryption, HKDF key derivation, and P-256 raw point helpers       |
| [`lib-i18n`](https://github.com/keiyoushi/extensions-source/tree/main/lib/i18n)                           | Internationalization helper (`Intl`) for multi-language UI strings in extensions        |
| [`lib-imagedecoder`](https://github.com/keiyoushi/extensions-source/tree/main/lib/imagedecoder)           | Decodes images to a `Bitmap` with the host app's decoder (AVIF, JPEG XL, HEIF)          |
| [`lib-lzstring`](https://github.com/keiyoushi/extensions-source/tree/main/lib/lzstring)                   | LZ-String decompression and compression                                                 |
| [`lib-publus`](https://github.com/keiyoushi/extensions-source/tree/main/lib/publus)                       | Handles Publus DRM-protected reader decryption, unscrambling, and page loading          |
| [`lib-secretstream`](https://github.com/keiyoushi/extensions-source/tree/main/lib/secretstream)           | ChaCha20/Poly1305/X25519 cryptography for secret-stream encrypted sources               |
| [`lib-speedbinb`](https://github.com/keiyoushi/extensions-source/tree/main/lib/speedbinb)                 | Processes, decrypts, and descrambles SpeedBinb reader payloads                          |
| [`lib-synchrony`](https://github.com/keiyoushi/extensions-source/tree/main/lib/synchrony)                 | JavaScript deobfuscation via the Synchrony engine (QuickJS sandbox)                     |
| [`lib-textinterceptor`](https://github.com/keiyoushi/extensions-source/tree/main/lib/textinterceptor)     | Renders plain text or HTML as a PNG image page                                          |
| [`lib-unpacker`](https://github.com/keiyoushi/extensions-source/tree/main/lib/unpacker)                   | Unpacks Dean Edwards-packed JavaScript; substring extraction helpers                    |
| [`lib-webviewpatch`](https://github.com/keiyoushi/extensions-source/tree/main/lib/webviewpatch)           | Makes WebView send requests without X-Requested-With, through the Keiyoushi Runtime     |

> [!NOTE]
> The table above highlights the most commonly used libraries. Check the `lib/` directory for the full list of available modules and their source files.

#### Adding a lib dependency

Declare the module in your extension's `build.gradle.kts`:

```kotlin
dependencies {
    implementation(project(":lib:<name>"))
}
```

> [!TIP]
> For multi-source themes in `lib-multisrc/`, use `api()` instead of `implementation()` so the dependency is transitively available to all extensions using the theme.

For example:

```kotlin
dependencies {
    implementation(project(":lib:dataimage"))
}
```

Gradle resolves transitive dependencies automatically, so you only need to declare the lib you are
directly using.

#### Creating a new lib

If no existing lib fits your needs and the functionality is generic enough to be shared across
multiple extensions, you can create a new one.

A lib follows this structure:

```console
lib/<mylibname>/
├── build.gradle.kts
└── src
    └── keiyoushi
        └── lib
            └── <mylibname>
                └── MyLib.kt
```

The `build.gradle.kts` must apply the `kei.plugins.library` plugin:

```kotlin
plugins {
    alias(kei.plugins.library)
}
```

If your lib depends on another lib, declare it in the same file:

```kotlin
plugins {
    alias(kei.plugins.library)
}

dependencies {
    implementation(project(":lib:other-lib")) // Replace with the actual other library name
}
```

Place your code in the package `keiyoushi.lib.<mylibname>`. Document public API with KDoc so
contributors can understand the lib without needing to read `CONTRIBUTING.md`.

Unit tests go in `lib/<mylibname>/test`, with fixtures in `lib/<mylibname>/test-resources`. CI runs
them for any lib that has a `test` directory.

#### Keiyoushi Runtime

The [Keiyoushi Runtime](https://github.com/keiyoushi/runtime) is an extension built in its own
repo. It carries code that should exist once per app process, not once per extension: code that
keeps process-wide state, native code, or anything large. Small pure helpers stay in an ordinary
lib here. Users install it from the runtime's
[GitHub releases](https://github.com/keiyoushi/runtime/releases/latest), and its own repo keeps it
updated; it isn't listed in this repo's index.

A runtime module is added in keiyoushi/runtime: its contract, an interface extending
`RuntimeContract`, is published as `com.github.keiyoushi.runtime:api-<module>`, and the runtime
serves the implementation. Contract rules and API levels are documented there.

A lib here calls a module through its contract. It declares the module and the API level it
needs, and depends on the module's api artifact, which brings in the runtime's `contract`
(`libs.keiyoushi.runtime.contract`):

```kotlin
keiyoushiRuntime {
    requires("<module>", api = 1)
}

dependencies {
    implementation(libs.keiyoushi.runtime.api.<module>)
}
```

```kotlin
private val runtime by lazy { RuntimeModules.<module>.bind<MyContract>() }
```

`RuntimeModules` is generated in the lib's package. Calls go to the newest runtime loaded in the
app. When the runtime is missing, older than the required API level, or lacks one of the
contract's functions, `bind()` or the call throws an `IOException` that tells the user what to
install or update. When a function reports a catalog ID it doesn't know (a patch, a format), turn
it into `RuntimeModules.<module>.needsUpdate("<id>")`, the same "Update Keiyoushi Runtime" error,
so "the runtime is too old" stays apart from "this device isn't supported".

The build doesn't check `requires` against a runtime release; raise the `keiyoushi-runtime` version in
`gradle/libs.versions.toml` when a lib needs a newer contract.

#### keiyoushi.utils (core utilities)

The `core/utils` module provides a set of shared extension functions that are available to all extensions
without any extra Gradle dependency. Prefer using these helpers instead of implementing your own equivalents, as they provide standardized and maintained solutions.
The utilities live in the `keiyoushi.utils` package and are imported individually.

##### JSON parsing - `parseAs`

Use `keiyoushi.utils.parseAs` to deserialize JSON. It works on `String`, `Response`, `InputStream`, and `JsonElement` receivers and uses the shared `jsonInstance` (a pre-configured `Json` with `ignoreUnknownKeys = true`). The `Response` and `InputStream` variants use efficient stream decoding and automatically close the stream after reading.

```kotlin
import keiyoushi.utils.parseAs

// From a Response (uses streaming and consumes the body):
val dto = response.parseAs<MyDto>()

// From a String:
val dto = jsonString.parseAs<MyDto>()

// With a transform applied before parsing (e.g., stripping JSONP callbacks):
val dto = response.parseAs<MyDto> { it.substringAfter("callback(").dropLast(1) }
```

**Do not** create a local `private val json: Json by injectLazy()` unless you specifically need a custom JSON configuration (e.g., `isLenient = true` or custom serializers). For standard parsing, the global instance is already available via `jsonInstance` and the `parseAs` helpers use it automatically.

##### JSON serialization - `toJsonString` / `toJsonRequestBody` / `toJsonElement`

Use `keiyoushi.utils.toJsonString` to serialize an object to a JSON string. If you are sending a POST/PUT request, use `keiyoushi.utils.toJsonRequestBody` to directly convert your object into an OkHttp `RequestBody` with the correct `application/json` media type. Use `keiyoushi.utils.toJsonElement` to convert any `@Serializable` object directly into a `JsonElement`.

```kotlin
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.toJsonRequestBody
import keiyoushi.utils.toJsonString

// To a RequestBody for OkHttp (recommended for APIs):
val body = myRequestDto.toJsonRequestBody()

// To a simple String:
val jsonString = myRequestDto.toJsonString()

// To a JsonElement:
val element = myRequestDto.toJsonElement()
```

##### JSON models (DTOs) and serialization

When defining `@Serializable` classes for JSON parsing, **do not** use `data class` unless you actually need data class features (like `copy()` or destructuring). Use a regular `class` instead to reduce the generated bytecode size.

Always use camelCase for Kotlin properties, except when mapping to external model properties that use snake_case (e.g., `thumbnail_url` in `SManga` or `date_upload` in `SChapter`). Only use `@SerialName` when the JSON key does not match the property name (e.g., mapping a snake_case JSON key like `cover_img` to `coverImg`, or an invalid Kotlin identifier like `_count` to `count`). If the JSON key already matches the property name exactly, `@SerialName` is redundant and should be omitted. It is also recommended to make fields `private` if they are only used internally (for instance, when mapping directly to `SManga` or `SChapter` within the DTO).

```kotlin
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// Bad: Using data class and snake_case variable names
@Serializable
data class MyDto(val manga_id: Int, val cover_img: String)

// Good: Regular class, camelCase variables mapped with @SerialName only when names differ, and private fields
@Serializable
class MyDto(
    @SerialName("manga_id") private val mangaId: Int,
    @SerialName("cover_img") private val coverImg: String,
    private val title: String, // No @SerialName needed if JSON key is "title"
    @SerialName("_count") private val count: Int, // Needed for invalid Kotlin identifiers
) {
    fun toSManga() = SManga.create().apply {
        url = mangaId.toString()
        thumbnail_url = coverImg
        this.title = title
    }
}
```

- **Use `@Serializable` classes instead of `JsonObject`:** Do not manually traverse `JsonObject` or `JsonArray`. Define `@Serializable` classes and use `parseAs<T>()`.
- **Map only used fields:** Do not map all fields from the JSON response in your DTOs if they are not used. Omit unused fields to keep the class clean and reduce bytecode.
- **Mandatory fields should not have defaults:** Do not provide default empty/null values to mandatory fields (like a manga's ID or title) in DTOs just to avoid parsing exceptions. Let the parser fail early so broken entries are detected.
- **Avoid `buildJsonObject` for requests:** Instead of manually building `JsonObject` with `buildJsonObject { put(...) }`, define a `@Serializable` request DTO class and use `toJsonRequestBody()`.
- **Avoid manual JSON string reading:** Avoid manually reading the response body as a string to parse JSON (e.g., `response.body.string()` or `response.peekBody(Long.MAX_VALUE).string()` outside of interceptors). Use `response.parseAs<T>()` directly, which handles efficient stream decoding and automatically closes the response body.

##### Protobuf parsing and serialization - `parseAsProto` / `toRequestBodyProto`

If a source's API uses Protocol Buffers (Protobuf) instead of JSON, use the `keiyoushi.utils` helpers to decode and encode the data. These extensions use a shared `protoInstance` and automatically handle resource management.

```kotlin
import keiyoushi.utils.decodeProtoBase64
import keiyoushi.utils.encodeProtoBase64
import keiyoushi.utils.parseAsProto
import keiyoushi.utils.toRequestBodyProto

// From a Response (automatically closes the body):
val dto = response.parseAsProto<MyProtoDto>()

// From a Response with a transform applied before decoding (e.g. skipping a 4-byte prefix):
val dto = response.parseAsProto<MyProtoDto> { source ->
    source.skip(4L)
    source
}

// Decoding a Base64-encoded Protobuf string:
val dto = base64String.decodeProtoBase64<MyProtoDto>()

// Encoding an object to a Base64-encoded Protobuf string:
val base64String = myDto.encodeProtoBase64()

// Creating a RequestBody for a POST request (defaults to application/protobuf):
val requestBody = myRequestDto.toRequestBodyProto()
```

If you only need to work with raw bytes, you can also use `.decodeProto()` and `.encodeProto()` directly on a `ByteArray`.

Do not create a local `private val proto: ProtoBuf by injectLazy()` unless you specifically need a custom configuration. For standard parsing, the global instance is already available and the `parseAsProto` helpers use it automatically.

##### Date parsing - `tryParse` helpers

Use the date helpers from `keiyoushi.utils` instead of parsing dates manually. They accept nullable
strings, return epoch milliseconds, and return `0L` when parsing fails.

For a self-describing ISO-8601 instant, such as `2024-01-06T00:00:00Z` or
the equivalent `2024-01-06T01:00:00+01:00`, use the `kotlin.time` helper:

```kotlin
import keiyoushi.utils.tryParse
import kotlin.time.Instant

chapter.date_upload = Instant.tryParse(dateStr)
```

For a site-specific format, declare a `java.time.format.DateTimeFormatter` at class or file level and
use the helper that matches the information in the input:

- `tryParseDate` for a date without a time. It resolves to the start of the day in the supplied zone.
- `tryParseDateTime` for a local date and time whose zone is supplied separately.
- `tryParseZonedDateTime` when the parsed text contains the offset or zone that should determine the
  instant.

```kotlin
import keiyoushi.utils.tryParseDate
import keiyoushi.utils.tryParseDateTime
import keiyoushi.utils.tryParseZonedDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val dateFormat = DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH)
private val dateTimeFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
private val zonedDateTimeFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssXXX")

chapter.date_upload = dateFormat.tryParseDate(dateStr, ZoneId.of("Europe/London"))
chapter.date_upload = dateTimeFormat.tryParseDateTime(dateStr, ZoneId.of("Asia/Tokyo"))
chapter.date_upload = zonedDateTimeFormat.tryParseZonedDateTime(dateStr)
```

The date and local date-time helpers default to `ZoneId.systemDefault()`. Pass an explicit zone when
the site's zone is known so results do not depend on the user's device. Use the appropriate `Locale`
when a pattern contains locale-sensitive text such as month names. Offset and zone pattern letters
must not be quoted; for example, use `XXX`, not a literal `'Z'`, when calling
`tryParseZonedDateTime`.

Do not use `SimpleDateFormat` for new code. Its `keiyoushi.utils.tryParse` overload is deprecated in
favor of these `kotlin.time` and `java.time` helpers.

##### HTTP requests - `OkHttpClient.get` / `post` / `put` / `head`

Always make requests with the `keiyoushi.network` suspend extensions on `OkHttpClient` - `get`,
`post`, `put`, and `head`. Use them for every request inside your `KeiSource` suspend functions
(`getPopularMangaList`, `getSearchMangaList`, `fetchMangaUpdate`, `getPageList`, etc.) instead of
building a `Request` and calling `client.newCall(request).execute()`/`.await()` by hand.

`get` and `post` take a `Fetch`, which sends the headers a browser sends for that kind of request (see
[Browser headers](#browser-headers)). Pick the one named after the filter the site's own request shows under in the
browser's DevTools Network tab:

| DevTools filter | `Fetch`          | For                                                            |
|-----------------|------------------|----------------------------------------------------------------|
| Doc             | `Fetch.DOCUMENT` | opening a page; submitting a form                              |
| Fetch/XHR       | `Fetch.XHR`      | JSON APIs, ajax, GraphQL                                       |
| JS              | `Fetch.SCRIPT`   | reading a script, e.g. for an API key                          |
| Img             | `Fetch.IMAGE`    | images                                                         |
| -               | `Fetch.NONE`     | only when the request has to go out as built                   |

```kotlin
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.post

// Inside a source, headers can be omitted - your own `headers` are used automatically:
val document = client.get("$baseUrl/series/$slug", Fetch.DOCUMENT).asJsoup()
val results = client.get("$baseUrl/api/search?q=$query", Fetch.XHR).parseAs<SearchDto>()

// The page the request comes from, e.g. the chapter page for the reader's calls:
val pages = client.get("$apiUrl/chapter/$id", Fetch.XHR.from(getChapterUrl(chapter))).parseAs<PagesDto>()

// With other headers, and a request body:
val response = client.post("$baseUrl/api/search", apiHeaders, Fetch.XHR, body)
```

- `url` may be a `String` or an `HttpUrl`.
- `ensureSuccess` (default `true`) throws if the response isn't 2xx; pass `ensureSuccess = false` to inspect non-2xx
  responses yourself.
- `get`/`head` also take a `cacheControl` (defaults to a 10-minute max-age).
- `from` is the page the request comes from; a path is resolved against `baseUrl`. It goes out as `Referer` the way
  browsers send it: in full to the same origin, as the origin elsewhere, and not at all from https to http.
- Always wrap the returned `Response` in `response.use { ... }` or consume it with `parseAs`/`asJsoup`, which close it
  for you.
- With a `User-Agent` that identifies none of Chrome, Firefox, Safari or WKWebView (an app's own API client) no browser headers are added,
  so a `Fetch` is fine there too.
- `get` and `post` always take a `Fetch`; pass `Fetch.NONE` for a request that has to go out as built. `put` and
  `head` send it as built.
- For a request the helpers don't cover (another method, or one built from another request), build the `Request`
  yourself and send it with `client.call(request)`, which takes `ensureSuccess` too. It goes out as built unless you
  set a `Fetch` on the builder with `.fetch(Fetch.XHR)` and so on.

##### Rate limiting - `rateLimit`

To prevent IP bans and respect source server capacity, configure client rate limiting via `OkHttpClient.Builder.configureClient()` using `keiyoushi.network.rateLimit`:

```kotlin
import keiyoushi.network.rateLimit
import kotlin.time.Duration.Companion.seconds

override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder =
    rateLimit(permits = 2, period = 1.seconds)
```

- `permits`: Number of requests allowed within the sliding window `period`.
- `period`: Duration of the sliding window (defaults to `1.seconds`).
- `interval`: Optional minimum delay between consecutive request dispatches to smooth burst traffic (defaults to `Duration.ZERO`).
- `shouldLimit`: Optional predicate `(HttpUrl) -> Boolean` to restrict rate limiting to specific hosts or paths. Multiple `rateLimit` rules can be chained, evaluated in definition order:

```kotlin
override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder =
    rateLimit(permits = 2, period = 1.seconds) { it.host == "api.example.com" }
        .rateLimit(permits = 10, period = 1.seconds) { it.host == "img.example.com" }
```

##### Custom cookies - `addCookie`

Use `keiyoushi.network.addCookie` on an `OkHttpClient.Builder` (inside `configureClient()`) to inject custom cookies while
preserving unrelated cookies already attached to the request. If the request already contains a
cookie with the same name, the configured value replaces it. Inside a `KeiSource`, the domain
defaults to the source's current `baseUrl` and is resolved again for every request, so generated
mirror and custom-URL preferences keep working after a runtime change:

```kotlin
import keiyoushi.network.addCookie

override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder =
    addCookie(
        listOf(
            "adult" to "1",
            "reader" to "web",
            "quality" to "high",
        ),
    )
```

Pass a lambda when cookie values must also be resolved for every request:

```kotlin
override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder =
    addCookie { listOf("locale" to localePreference()) }
```

For a domain unrelated to `baseUrl`, pass a domain lambda. Calls can be chained to configure
multiple domains; configurations are checked in call order and the first matching domain is used:

```kotlin
override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder =
    addCookie("site-cookie" to "1")
        .addCookie({ apiUrl.toHttpUrl().host }, "api-cookie" to "1")
```

Do not manually set the `Cookie` header for this purpose. Doing so replaces all existing cookies,
including Cloudflare cookies set through WebView, which can break login and challenge solving.

##### WebView execution - `runWebView` / `getLocalStorage`

When a source needs a real browser environment (e.g. to solve a JS challenge, run obfuscated
client-side code, or read a token out of `localStorage`), use `keiyoushi.utils.runWebView` instead
of instantiating a `WebView` manually.

```kotlin
import keiyoushi.utils.runWebView

val html = runWebView<String> {
    onPageFinished { url ->
        evaluateJs("document.documentElement.outerHTML") { html ->
            resolve(html)
        }
    }
    loadUrl(targetUrl)
}
```

- `runWebView(timeout, configure)` suspends until `resolve`/`reject` is called inside `configure`, or `timeout` (default 30s) elapses; it always runs on the main thread internally.
- The `WebViewScope` DSL exposes:
  - **Settings:** `javaScriptEnabled`, `domStorageEnabled`, `blockImages`, `useWideViewPort`, `loadWithOverviewMode`, `userAgent` (spoofs matching `Sec-CH-UA` client hints on Chromium 119+), `mixedContentMode`, and `setOriginMatchedHeader(name, value, allowedOriginRules)` (Chromium 142+, rejects the run if unsupported, so check `originMatchedHeaderSupported` first where the run can go on without it; sets a header on every request to the matching origins in place of WebView's own value; it is set on the WebView's profile, so it stays for every WebView of the app until the app is closed). Audio is always muted automatically across all `runWebView` instances (Chromium 122+).
  - **Navigation hooks:** `onPageStarted`, `onPageFinished`, `onReceivedError`.
  - **Request interception:** `interceptRequest` to inspect/replace/block resource loads (runs on a background thread). `proxyRequest(request, client) { ... }` sends a GET through a KeiSource client instead and hands the response to the WebView: the headers WebView passes, after the optional edit block, plus the browser headers of its `User-Agent`. WebView's own `X-Requested-With` is added after interception, so it isn't sent. It returns null for what it leaves to the WebView (other methods, subframes, stylesheets, fonts).
  - **Pre-DOM JavaScript Injection** (like the bridges below, call these before `loadUrl`/`loadData`; they only apply to later navigations):
    - `injectAtDocumentStart(script, allowedOriginRules)`: Injects JavaScript before any page or inline script runs on matching origins. Returns a `ScriptHandle` with `.remove()` to cancel future injections. Essential for hooking APIs (`window.fetch`, `XMLHttpRequest`, `WebSocket`, etc.) before anti-bot scripts execute. Requires Chromium 91+; on older engines (< Chromium 91), falls back to `onPageStarted` injection with debug logging - the fallback only reaches the main frame and may run after inline scripts.
    - `addJavaScriptOnEvent(script, event, worldName, allowedOriginRules)`: Injects on `InjectionEvent.DOCUMENT_START` (default) or `InjectionEvent.DOCUMENT_END`, optionally targeting an isolated execution `worldName`. **Requires Chromium 146+**; has **no fallback** and immediately fails (`reject`s) on older engines.
  - **JavaScript Bridges:**
    - `webMessageBridge(name, allowedOriginRules, worldName, handler)`: Modern, asynchronous, origin-scoped 2-way message bridge (`window.<name>.postMessage(msg)` and `window.<name>.onmessage`). The handler receives `(message, replyProxy)` where `replyProxy.postMessage(reply)` and `replyProxy.evaluateJs(script)` can interact with the sender frame, and `replyProxy.sourceOrigin`/`replyProxy.isMainFrame` identify it. Both calls work from any thread, but a `replyProxy` belongs to the page that sent the message: calls may go unanswered once the frame navigates, so use a timeout and have the new page send a message. `replyProxy.evaluateJs` passes JSON text to its callback, gives null or the text `null` when the script failed or the page went away, and doesn't await promises. A simplified `(message) -> Unit` overload is also available. The handler runs on the main thread. The default `allowedOriginRules` of `*` lets every frame (including third-party iframes) post messages, so restrict it to the expected origin (e.g. `setOf("https://example.com")`) whenever a message can complete the run. Requires Chromium 116+ (`replyProxy.evaluateJs` requires Chromium 146+ and rejects otherwise); on older WebView engines (< Chromium 116), transparently falls back to an `addJavascriptInterface` bridge exposing `window.<name>.postMessage(message)` with debug logging (replying via `replyProxy` is unsupported on the fallback path and rejects; origin rules are ignored and the sender origin is null). With a `worldName`, the object exists only in that isolated world, so only scripts injected into the same world with `addJavaScriptOnEvent` can reach it; they share the page's DOM but none of its JavaScript. That requires Chromium 146+ and rejects otherwise, with no fallback.
  - **Execution & Navigation:** `loadUrl`, `loadData`, `stopLoading`, `evaluateJs`, and `poll(interval)` to repeat checks on the main thread until resolved.
  - **Showing the WebView:** `showToUser(area)` shows the run's WebView over the app for a check that wants a tap, `hideFromUser()` hides it again, with the page still running. Call `showToUser` on the main thread, e.g. from `poll` or `onPageFinished`. With `area`, a CSS selector, only that element shows, e.g. `TURNSTILE_AREA` for a Turnstile checkbox. Show it only once the check hasn't passed by itself for a few seconds. It returns false when the app isn't in the foreground or the user dismissed it for the same site in the last few minutes; the run's timeout waits while it's shown and the user is in the app, for at most three minutes after it was first shown, and the run fails with "Captcha cancelled" if the user dismisses it.
- For the common case of just reading a `localStorage` value after loading a page, use the ready-made `getLocalStorage(url, key)` helper instead of writing your own `runWebView` call.
- `runWebViewBlocking(call, ...)` exists for non-suspend call sites (e.g. inside an OkHttp interceptor where you must pass the interceptor's chain.call()) - only use it there, never from a suspend function.

##### Filter helpers - `firstInstance` / `firstInstanceOrNull`

Use these instead of `filterIsInstance<T>().first()` / `filterIsInstance<T>().firstOrNull()`.

```kotlin
import keiyoushi.utils.firstInstance
import keiyoushi.utils.firstInstanceOrNull

val genreFilter = filters.firstInstanceOrNull<GenreFilter>()
```

##### SharedPreferences - `getPreferences` / `getPreferencesLazy`

Use these instead of accessing `Injekt` manually. Both accept an optional `migration: SharedPreferences.() -> Unit` lambda that executes on the `SharedPreferences` instance upon initialization, allowing you to migrate old keys cleanly:

```kotlin
import keiyoushi.utils.getPreferences
import keiyoushi.utils.getPreferencesLazy

// Inside your KeiSource / HttpSource class:
private val preferences by getPreferencesLazy {
    // Optional migration block executed on initialization:
    val oldSetting = getString("old_key", null)
    if (oldSetting != null) {
        edit().putString("new_key", oldSetting).remove("old_key").apply()
    }
}
```

> [!NOTE]
> `getPreferences()` and `getPreferencesLazy()` are extension functions on `HttpSource`. If you need to access preferences from a context without a source receiver (e.g. inside a helper class), use the top-level `getPreferences(sourceId)` function instead.

##### Next.js data extraction - `extractNextJs` / `extractNextJsRsc`

If the site is built with Next.js, use `keiyoushi.utils.extractNextJs` on a `Document` or `Response`,
or `keiyoushi.utils.extractNextJsRsc` on a raw RSC response string to pull typed data out of the
hydration payload without fragile HTML scraping.

```kotlin
import keiyoushi.utils.extractNextJs

val data = response.extractNextJs<MyDto>()
// Or with an explicit predicate:
val data = document.extractNextJs<MyDto> { element ->
    element is JsonObject && "slug" in element
}
```

For client-side navigation responses (`text/x-component` content type), pass the `rsc: 1`
request header. You can call `response.extractNextJs<T>()` directly on the `Response` object;
the utility automatically inspects the `Content-Type` header and safely routes to `extractNextJsRsc`
for you without needing to manually extract the response body string.

##### Extracting URLs - `setUrlWithoutDomain` + `absUrl`

When extracting URLs from HTML, prefer `element.absUrl("href")` or `element.attr("abs:href")` over manually concatenating `baseUrl` + `path`. Combined with `setUrlWithoutDomain()`, this safely handles both absolute and relative links.

```kotlin
// Risky - setUrlWithoutDomain cannot resolve all relative URLs:
setUrlWithoutDomain(element.attr("href"))
// Safe:
setUrlWithoutDomain(element.absUrl("href"))
```

##### GraphQL Requests - `graphQLBody` / `parseGraphQLAs`

If a source uses a GraphQL API, use the dedicated `keiyoushi.utils` helpers to build requests and
parse responses. These utilities automatically serialize variables, encode payload structures, and
throw a `GraphQLException` if the response contains GraphQL errors.

```kotlin
import keiyoushi.utils.graphQLBody
import keiyoushi.utils.parseGraphQLAs

// Define your variables as a @Serializable class
val variables = MyVariablesDto(page = 1)

// Build the POST RequestBody:
val body = graphQLBody(
    query = $$"""
    query SearchManga($page: Int!) {
      mangas(page: $page) {
        id
      }
    }
    """,
    operationName = "SearchManga",
    variables = variables, // supports @Serializable types or JsonElement
)
val response = client.post("$baseUrl/graphql", headers, Fetch.XHR, body)

// Parsing the response (automatically extracts the "data" object):
val data = response.parseGraphQLAs<MyResponseDto>()
```

Inside a `KeiSource`, build the payload with `graphQLBody` and send it with
[`client.post`](#http-requests---okhttpclientget--post--put--head):

```kotlin
val data = client.post(
    url = "$baseUrl/graphql",
    fetch = Fetch.XHR,
    body = graphQLBody(
        operationName = "SearchManga",
        query = SEARCH_QUERY,
        variables = variables,
    ),
).parseGraphQLAs<MyResponseDto>()
```

##### GraphQL GET requests - `graphQLGet`

For sources that send GraphQL over HTTP GET instead of POST, use the suspend `OkHttpClient.graphQLGet`.
It sends the request and returns the `Response`, taking the source's own `headers` when none are
passed. `ensureSuccess` behaves as in [HTTP requests](#http-requests---okhttpclientget--post--put--head),
and it additionally takes a `cacheControl`, defaulting to a 10-minute max-age, and a required `fetch`, passed by name.

```kotlin
import keiyoushi.utils.graphQLGet

val data = client.graphQLGet(
    url = "$baseUrl/graphql",
    operationName = "SearchManga",
    query = SEARCH_QUERY,
    variables = variables,
    fetch = Fetch.XHR,
).parseGraphQLAs<MyResponseDto>()
```

For sources that use [Automatic Persisted Queries (APQ)](https://www.apollographql.com/docs/kotlin/advanced/persisted-queries/), pass the result of `persistedQueryExtension(sha256Hash)` as the `extensions` parameter and omit `query`:

```kotlin
import keiyoushi.utils.graphQLBody
import keiyoushi.utils.persistedQueryExtension

val body = graphQLBody(
    operationName = "SearchManga",
    variables = variables,
    extensions = persistedQueryExtension("abc123sha256...")
)
val response = client.post("$baseUrl/graphql", headers, Fetch.XHR, body)
```

Add `GraphQLErrorInterceptor` to the `OkHttpClient` to also convert a non-2xx response carrying a GraphQL error payload into a `GraphQLException` instead of a generic HTTP error. It only inspects non-2xx responses - a 200 OK response whose body contains a GraphQL `errors` array is not covered by the interceptor, so you still need `parseGraphQLAs`/`response.parseGraphQLAs<T>()` to catch that common case:

```kotlin
import keiyoushi.utils.GraphQLErrorInterceptor

override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder =
    addInterceptor(GraphQLErrorInterceptor())
```

##### JsonElement accessor helpers

`keiyoushi.utils` provides concise read-only accessors for traversing raw `JsonElement` trees. Import individually as needed:

```kotlin
import keiyoushi.utils.array
import keiyoushi.utils.boolean
import keiyoushi.utils.booleanOrNull
import keiyoushi.utils.get
import keiyoushi.utils.getArray
import keiyoushi.utils.getArrayOrNull
import keiyoushi.utils.getObject
import keiyoushi.utils.getObjectOrNull
import keiyoushi.utils.int
import keiyoushi.utils.intOrNull
import keiyoushi.utils.long
import keiyoushi.utils.longOrNull
import keiyoushi.utils.obj
import keiyoushi.utils.string
import keiyoushi.utils.stringOrNull

val root: JsonElement = response.parseAs()

// Accessing fields and array indices:
val title = root["data"]["title"].string
val count = root["data"]["count"].int
val firstItem = root["data"]["items"][0]
val items = root["data"]["items"].array
val nested = root["data"]["meta"].obj

// Null-safe accessors (return null when element is missing or null):
val subtitle = root["data"]["subtitle"]?.stringOrNull
val score = root["data"]["score"]?.intOrNull
val id = root["data"]["id"]?.longOrNull
val isFinished = root["data"]["is_finished"]?.booleanOrNull

// JsonObject-specific array and object accessors (on a non-null JsonObject):
val chapters = root["data"]!!.obj.getArray("chapters") // or getArrayOrNull
val meta = root["data"]!!.obj.getObject("metadata")    // or getObjectOrNull
```

`element[key]` and `element[index]` return `JsonElement?` (null-safe). The non-null terminal accessors (`.string`, `.int`, `.long`, `.boolean`) throw if the element is null. The null-safe accessors (`.stringOrNull`, `.intOrNull`, `.longOrNull`, `.booleanOrNull`) return null instead. `JsonObject` also provides `getStringOrNull`, `getIntOrNull`, `getLongOrNull`, and `getBooleanOrNull` variants for optional fields.

Prefer these over writing `element.jsonObject["key"]?.jsonPrimitive?.content` manually.

##### ZIP streaming - `zipDirectory` / `readZipEntry`

For sources that serve manga pages as remote ZIP archives, the `keiyoushi.zip` package reads the central directory and individual entries with HTTP Range requests, without downloading the whole file:

```kotlin
import keiyoushi.zip.readZipEntry
import keiyoushi.zip.zipDirectory
import okio.buffer

// 1. Fetch and parse the ZIP central directory:
val directory = client.zipDirectory(zipUrl)

// 2. Find an entry by name and read its decompressed bytes:
val entry = directory.entries.first { it.name == "001.jpg" }
val imageBytes = client.readZipEntry(zipUrl, entry).buffer().readByteArray()
```

Both are suspend `OkHttpClient` extensions that take the source's own `headers` unless you pass some. `client.zipDirectory` gets the archive size from `Content-Range` and handles ZIP64; both need a server that honours the Range header and throw an `IOException` otherwise; `client.readZipEntry` streams and decompresses only that one entry. Use them instead of downloading the full ZIP into a `ZipInputStream`, which forces the entire archive into memory.

Entry names are read as UTF-8 unless the archive stores them in a local charset without flagging them, as Japanese archivers often do with Shift-JIS. Pass that charset for those: `client.zipDirectory(zipUrl, charset = Charset.forName("MS932"))`. Names the archive flags as UTF-8, or that carry a matching Info-ZIP Unicode Path field, are still read as UTF-8.

To serve entries as pages from an image interceptor, which can't suspend, put the entry's fields in the page URL (`localHeaderAllowance` too, for long names) and read it with the blocking building blocks: `chain.proceed(request.newBuilder().range(dataRange(offset, compressedSize, localHeaderAllowance)).build())`, then `readEntry(response.rangeSource(), compressedSize, method)`; `rangeSource()` throws an `IOException` when the server ignored the Range header. Malformed or encrypted entries throw `ZipException`, an `IOException`, so they fail the image load like any network error.

##### Firestore - `Firestore` / `structuredQuery` / `fieldsAs`

For sites that read a public Firebase Firestore database, the `keiyoushi.firestore` package reads it anonymously, the way the site's web client does, and hands back each document's fields as plain JSON:

```kotlin
import keiyoushi.firestore.Firestore
import keiyoushi.firestore.ListenTarget
import keiyoushi.firestore.structuredQuery

private val firestore = Firestore(
    PROJECT_ID,
    apiKey = API_KEY,
    appId = APP_ID, // only needed for listen
    client = { client },
    headers = { headers },
)

// One document, read into a @Serializable DTO:
val manga = firestore.getDocument("manga/$id").fieldsAs<MangaDto>()

// A whole collection, following every page:
val all = firestore.listAllDocuments("manga", mask = listOf("title", "cover"))
    .map { it.id to it.fieldsAs<MangaDto>() }

// A query under a parent document:
val query = structuredQuery("chapters") {
    where(eq("public", true))
    orderBy("number", descending = true)
}
val chapters = firestore.runQuery(query, parent = "manga/$id")

// Through the Listen channel:
val viaListen = firestore.listen(listOf(ListenTarget.document("manga/$id")))
```

Take `projectId`, `apiKey` and `appId` from the site's Firebase config. Paths are relative to the database's `documents` root. `listen` reads through the web SDK's Listen channel and keeps working for projects whose REST quota is spent (REST answers `RESOURCE_EXHAUSTED`). Errors throw `FirestoreException`, an `IOException`; check its `status` (`NOT_FOUND`, `PERMISSION_DENIED`, `RESOURCE_EXHAUSTED`, ...) to tell them apart. Each call takes an optional `headers` that replaces the constructor's, e.g. for a signed-in session.

##### Jsoup helpers - `asJsoup` / `attrOrNull` / `textOrNull`

`keiyoushi.utils` provides convenient extensions for Jsoup parsing:

```kotlin
import keiyoushi.utils.asJsoup
import keiyoushi.utils.attrOrNull
import keiyoushi.utils.ownTextOrNull
import keiyoushi.utils.selectLast
import keiyoushi.utils.textOrNull
import org.jsoup.parser.Parser

// Parse a standard HTML response (streams body and closes response):
val doc = response.asJsoup()

// Parse an HTML string resolving relative links against baseUrl:
val doc = htmlString.asJsoup(baseUrl)

// Parse an XML/RSS response with a custom parser (automatically closes response):
val xmlDoc = response.asJsoup(Parser.xmlParser())

// Null-safe attribute (returns null if attribute is missing or blank):
val imageUrl = element.attrOrNull("data-src") ?: element.attrOrNull("src")

// Select the last matching element in a query:
val lastChapterElement = document.selectLast(".chapter-item")

// Null-safe text extraction (returns null when empty):
val title = element.textOrNull()
val directText = element.ownTextOrNull() // excludes text of nested child elements
```

##### Description builder - `describe` / `MarkdownDescription` / `toMarkdown` / `escapeMarkdown` / `ratingStars`

`SManga.description` is Markdown. In manga details, set it with `describe(lang) { }`: it builds the text, and sets the
rating (0-100), alternative titles, trackers, external links and original language on the manga instead of printing
them; the app shows those itself, and on an app without one of them the conversion prints it after the description,
under its label in the source's `lang` (`core/assets/strings.json`). A link to a tracker's page is a tracker. With
`inPlace = true`, `altTitles` and `links` are printed where they're added on such apps instead:

```kotlin
import keiyoushi.source.model.SManga
import keiyoushi.utils.describe
import keiyoushi.utils.percentOf

describe(lang) {
    rating(percentOf(score, max = 10), votes = votes) // sets SManga.rating, 0-100
    info(year, type)
    description(document.selectFirst(".synopsis"))
    field("Publisher", publisher)
    originalLanguage("ko") // a BCP 47 tag
    altTitles(altTitles)
    trackers(SManga.Tracker.AniList to anilistId)
    links(listOf("Official" to officialUrl))
}
```

Use `MarkdownDescription.Builder` directly for text that isn't a manga's details (a chapter's or a page's), where it
prints everything. It adds sections in call order, escapes site text and skips empty input:

```kotlin
import keiyoushi.utils.MarkdownDescription

description = MarkdownDescription.Builder()
    .rating(score) // out of 10, or set `max`; optional `votes`. On its own line
    .info(year, type) // a run of info and fields shares one line, right under the rating
    .separator() // a horizontal rule, dropped when it would come first, last or doubled
    .description(document.selectFirst(".synopsis")) // HTML or plain text; `markdown()` for site Markdown
    .field("Publisher", publisher)
    .altTitles(altTitles)
    .links(listOf("AniList" to anilistUrl, "MyAnimeList" to malUrl))
    .build() // null when empty
```

Outside the builder, `Element.toMarkdown()`, `String.escapeMarkdown()` and `ratingStars()` do the same for one piece.

##### Cryptography - `decodeHex` / `rc4` / `xor` / AES helpers

For encrypted APIs, descramblers, and image decryption:

```kotlin
import keiyoushi.network.XorInterceptor
import keiyoushi.utils.aesCbc
import keiyoushi.utils.aesDecrypt
import keiyoushi.utils.aesDecryptWithPrependedIv
import keiyoushi.utils.aesEncrypt
import keiyoushi.utils.aesGcm
import keiyoushi.utils.cryptoJsDecrypt
import keiyoushi.utils.decodeHex
import keiyoushi.utils.hmacSha256
import keiyoushi.utils.md5
import keiyoushi.utils.rc4
import keiyoushi.utils.sha256
import keiyoushi.utils.xor

// Decode an even-length hex string into a ByteArray:
val keyBytes = "616263".decodeHex()

// MD5 / SHA-256 / SHA-512 digests and HMAC-SHA256 of a ByteArray or a String's UTF-8 bytes.
// Use the stdlib toHexString() for the lowercase hex form:
val sign = (path + API_KEY).md5().toHexString()
val aesKey = "$userId$fileId".sha256()
val signature = message.hmacSha256(SIGNING_KEY.encodeToByteArray()).toHexString()

// Symmetric RC4 stream cipher (serves for both encryption and decryption; skip defaults to 0):
val decrypted = cipherBytes.rc4(key = keyBytes)

// Streaming XOR decryption on Response, ResponseBody, Source, or ByteArray (single-byte or cyclic multi-byte):
val decryptedResponse = response.xor(keyBytes)

// XOR image interceptor extracting decryption key from request (e.g. from URL fragment):
client.newBuilder()
    .addInterceptor(XorInterceptor { it.url.fragment?.decodeHex() })
    .build()

// Or with a fixed static key (ByteArray or Byte, optionally pass a request predicate):
client.newBuilder()
    .addInterceptor(XorInterceptor(keyBytes))
    .build()

// In-memory AES decryption / encryption:
val decryptedBytes = ciphertext.aesDecrypt(aesCbc(key = keyBytes, iv = ivBytes))
val encryptedBytes = plaintext.aesEncrypt(aesGcm(key = keyBytes, iv = ivBytes))

// Streaming response AES decryption:
override fun getImage(page: Page): Response {
    val response = super.getImage(page)
    return response.aesDecrypt(aesCbc(key = keyBytes, iv = ivBytes))
}

// CryptoJS.AES.decrypt(ciphertext, passphrase) compatible (Base64 "Salted__" payload, EVP_BytesToKey MD5).
// Throws on failure. Use evpBytesToKey() directly for other ciphers or key sizes:
val json = encrypted.cryptoJsDecrypt(PASSPHRASE)

// Or decryption for streams with prepended IV:
override fun getImage(page: Page): Response {
    val response = super.getImage(page)
    return response.aesDecryptWithPrependedIv(key = keyBytes, ivSize = 16)
}
```

##### Binary endian helpers

For binary protocols, packed streams, or custom file headers:

```kotlin
import keiyoushi.utils.readIntBigEndian
import keiyoushi.utils.readIntLittleEndian
import keiyoushi.utils.readLongLittleEndian
import keiyoushi.utils.readUIntLittleEndian
import keiyoushi.utils.readUShortBigEndian
import keiyoushi.utils.readUShortLittleEndian
import keiyoushi.utils.writeIntBigEndian
import keiyoushi.utils.writeIntLittleEndian

val intLE = bytes.readIntLittleEndian(offset = 0)
val intBE = bytes.readIntBigEndian(offset = 4)
val uShortLE = bytes.readUShortLittleEndian(offset = 8)
val uIntLE = bytes.readUIntLittleEndian(offset = 10)
val longLE = bytes.readLongLittleEndian(offset = 14)

bytes.writeIntLittleEndian(offset = 0, value = 1234)
bytes.writeIntBigEndian(offset = 4, value = 5678)
```

##### Decompression - `Inflater.inflate`

For decompressing zlib or raw DEFLATE streams and byte arrays:

```kotlin
import keiyoushi.utils.inflate
import okio.Source

// nowrap = false (default) for standard zlib streams:
val decompressedBuffer = source.inflate(nowrap = false) // source is an okio.Source
val decompressedBytes = byteArray.inflate(nowrap = false)

// nowrap = true for raw DEFLATE streams without zlib headers:
val rawBytes = byteArray.inflate(nowrap = true)
```

##### SeedRandom - seeded pseudo-random generator

A pure Kotlin port of David Bau's `seedrandom` (formerly in `:lib:seedrandom`, now built into `keiyoushi.utils`):

```kotlin
import keiyoushi.utils.SeedRandom

val rng = SeedRandom("seed_key")
val randomDouble = rng.nextDouble() // returns a Double in [0, 1)
val shuffled = rng.shuffle(listOf("A", "B", "C"))
```

#### Additional dependencies

If you find yourself needing additional functionality, you can add more dependencies to your `build.gradle.kts`
file. Many of [the dependencies](https://github.com/mihonapp/mihon/blob/main/app/build.gradle.kts)
from the app are exposed to extensions by default.

> [!NOTE]
> Several dependencies are already exposed to all extensions via Gradle's version catalog.
> To view which are available check the `gradle/libs.versions.toml` file.

Notice that we're using `compileOnly` instead of `implementation` if the app already contains it.
You could use `implementation` instead for a new dependency, or if you prefer not to rely on whatever
the main app has at the expense of app size.

> [!TIP]
> Use `compileOnlyApi` (not `compileOnly`) when a dependency is provided by the app but also needs to be visible to consumers of your module (e.g. when building a theme or a library).

> [!IMPORTANT]
> Using `compileOnly` restricts you to versions that must be compatible with those used in
> [the latest stable version of the app](https://github.com/mihonapp/mihon/releases/latest).

### Extension main class

The class annotated with `@Source` and referenced by your `source {}` block(s). **All
extensions must implement `KeiSource`** (`libVersion = "1.6"`), either directly or through a theme.
A `@Source` class that extends `HttpSource` directly fails the build.

> [!NOTE]
> `className` is set to `keiyoushi.source.Generated` automatically by the build system.

| Class              | Description                                                                                                                                                                                     |
|--------------------|-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `SourceFactory`    | **Obsolete.** Used to expose multiple `Source`s manually. With `source {}` blocks, this is generated automatically.                                                                             |
| `KeiSource`        | **The base class for all online sources** (`libVersion = "1.6"`). A suspend-based API. Use this directly or extend a `KeiSource`-based theme base class. See [KeiSource](#keisource) below.     |
| `HttpSource`       | Superclass of `KeiSource`. Do not extend it directly; `@Source` classes that do fail the build.                                                                                                 |
| `ParsedHttpSource` | Deprecated, use `KeiSource` instead.                                                                                                                                                            |

#### KeiSource

`KeiSource` (package `keiyoushi.source`) is a suspend-function-based source API. Use it for every
new source.

Methods you must implement (no default - the class will not compile without them):

| Method                                                                                                                               | Notes                                                                                                                                      |
|--------------------------------------------------------------------------------------------------------------------------------------|--------------------------------------------------------------------------------------------------------------------------------------------|
| `suspend fun getPopularMangaList(page: Int): MangasPage`                                                                             | Make your HTTP calls with `client` (see [HTTP requests](#http-requests---okhttpclientget--post--put--head)) directly inside this function. |
| `suspend fun getLatestMangaList(page: Int): MangasPage`                                                                              | Only called when `supportsLatest` is `true` (defaults to `true` on `KeiSource`).                                                           |
| `suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage`                                          | Plain-text/filter search only; URL search queries are already routed to `getMangaByUrl`/`getMangasByUrl` instead.                          |
| `suspend fun fetchMangaUpdate(manga: SManga, chapters: List<SChapter>, fetchDetails: Boolean, fetchChapters: Boolean): SMangaUpdate` | See below - whether to honor the flags depends on whether details and chapters come from the same request.                                 |
| `suspend fun getPageList(chapter: SChapter): List<Page>`                                                                             | Fetch and parse the page list directly here.                                                                                               |

Optional overrides (each has a working default; override only when your source needs different behavior):

| Method                                                             | Default                                                          | Override when...                                                                                                                                                                                        |
|----------------------------------------------------------------------|----------------------------------------------------------------|------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `fun getHomeUrl(): String`                                            | Returns `baseUrl`.                                              | The browse screen's "Open in WebView" action should land somewhere other than `baseUrl` (e.g. the source's real site differs from the API host used as `baseUrl`).                                      |
| `suspend fun getImageUrl(page: Page): String`                         | Not called unless a `Page.imageUrl` is empty.                   | A page's image URL can't be determined upfront in `getPageList` and must be resolved lazily once the chapter is opened - see [Chapter Pages](#chapter-pages). Make your request with `client` and return the URL directly. |
| `fun getImageRequest(page: Page): Request`                            | A GET of `page.imageUrl` with `headers`.                        | The image needs other headers or a different URL. A GET without a `Fetch` is sent with `imageFetch`. See [Browser headers](#browser-headers). |
| `val imageFetch: Fetch`                                               | `Fetch.IMAGE`.                                                  | The site's page images or covers must go out as built, without browser image headers: `Fetch.NONE`.                                                                                     |
| `fun getMangaUrl(manga: SManga): String`                              | Returns `baseUrl + manga.url`.                                  | That doesn't land on the manga's real page. Since `SManga.url` is recommended to hold just an ID/slug rather than a full relative path (see [Misc notes](#misc-notes)), the default concatenation often isn't a valid path by itself - override to build the real URL from the ID/slug (e.g. `"$baseUrl/manga/${manga.url}"`).      |
| `fun getChapterUrl(chapter: SChapter): String`                        | Returns `baseUrl + chapter.url`.                                | Same reasoning as `getMangaUrl`, for chapters.                                                                                                                                                            |
| `suspend fun getMangaByUrl(url: HttpUrl): SManga?`                    | Throws (unimplemented).                                         | Almost always: this backs URL search (pasting/opening a manga link for this source). Return the manga with its details (it is marked `initialized`), or `null` if the URL isn't recognized - leaving this unimplemented means URL search crashes for this source.  |
| `suspend fun getMangasByUrl(url: HttpUrl, page: Int): MangasPage`     | Wraps `getMangaByUrl`'s result into a single-item `MangasPage`. | A URL can resolve to more than one manga (e.g. a listing/category page URL) - override this instead of/alongside `getMangaByUrl`.                                                                       |
| `val supportsRelatedMangas: Boolean`                                  | `false`.                                                         | Recommended whenever the site itself surfaces related/similar manga - set to `true` and implement `fetchRelatedMangaList`. **Only works on Komikku.**                                                   |
| `val supportRelatedMangasBySearch: Boolean`                           | `false`.                                                         | Related manga should fall back to searching the source by title when a direct related-manga list isn't available. **Only works on Komikku.**                                                           |
| `suspend fun fetchRelatedMangaList(manga: SManga): List<SManga>`      | Returns `emptyList()`.                                           | Only called when `supportsRelatedMangas` is `true`.                                                                                                                                                      |
| `val supportsFilterFetching: Boolean`                                 | `false`.                                                         | The source needs to fetch its filter options from the network - see filter fetching below.                                                                                                              |
| `suspend fun fetchFilterData(): JsonElement`                          | Returns `JsonNull`.                                              | Paired with `supportsFilterFetching = true`.                                                                                                                                                              |
| `fun getFilterList(data: JsonElement?): FilterList`                   | Returns an empty `FilterList`.                                   | The source has any filters at all, fetched or static.                                                                                                                                                    |
| `suspend fun fetchBaseUrls(client: OkHttpClient): List<String>`       | Returns an empty list.                                           | The site publishes its current domain and the source uses `mirrors` or `custom` - see [baseUrl modes](#baseurl-modes).                                                                                  |
| `fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder`    | No changes.                                                      | Timeouts, extra interceptors, cookie/cache/DNS config - `client` itself is `final` on `KeiSource`.                                                                                                       |
| `fun Headers.Builder.configureHeaders(): Headers.Builder`             | No changes.                                                      | Extra default headers beyond the `Referer` `KeiSource` already sets - `headersBuilder()` itself is `final`.                                                                                              |

**`fetchMangaUpdate`:** if manga details and the chapter list come from the same page or the same
API response, fetch and parse it once and return both the updated `SManga` and the full chapter
list, regardless of the `fetchDetails`/`fetchChapters` flags - there's no separate request to skip,
so honoring the flags would just mean discarding data you already parsed. If details and chapters
instead live behind separate pages/endpoints, only fetch what each flag actually asks for; when
both `fetchDetails` and `fetchChapters` are `true`, run them concurrently: `fetchMangaUpdate` returns
`keiyoushi.source.SMangaUpdate` (the callback shape of extensions-lib 1.7), and `KeiSource` runs its `manga` and
`chapters` callbacks concurrently.

```kotlin
import keiyoushi.source.SMangaUpdate

override suspend fun fetchMangaUpdate(
    manga: SManga,
    chapters: List<SChapter>,
    fetchDetails: Boolean,
    fetchChapters: Boolean,
): SMangaUpdate = SMangaUpdate(
    manga = { if (fetchDetails) getMangaDetails(manga) else manga },
    chapters = { if (fetchChapters) getChapterList(manga) else chapters },
)
```

`SMangaUpdate(manga, chapters)` takes values for the single-response case.

Behavior `KeiSource` gives you for free:

- **No manual request/parse split.** There is no `popularMangaRequest`/`popularMangaParse`,
  `pageListRequest`/`pageListParse`, etc. - make the request and parse the response in the same
  suspend function.
- **Automatic URL search:** `getSearchManga` inspects the query; if it parses as an `HttpUrl`, it
  calls `getMangasByUrl`/`getMangaByUrl` instead of `getSearchMangaList`. You do not need to handle
  this manually.
- **Headers:** `headersBuilder()` already sets `Referer` to `"$baseUrl/"` (with trailing slash); `Origin` is added per
  request by [browser headers](#browser-headers). Override `Headers.Builder.configureHeaders()` instead of
  `headersBuilder()` to add more.
- <a id="browser-headers"></a>**Browser headers:** a request with a `Fetch` other than `Fetch.NONE` (see
  [HTTP requests](#http-requests---okhttpclientget--post--put--head)), with a `User-Agent` identifying Chrome, Firefox, Safari or WKWebView, gets the headers
  that browser sends for that kind of request: client hints, `Accept-Language`, fetch metadata, `Accept`, `Priority`,
  and the default `Origin` only where browsers send one. Any other request goes out as built, apart from the `Referer`
  of `Fetch.from`.
  - On a `Request.Builder`, set it with `.fetch(Fetch.XHR)` and so on. In an interceptor, change a request with
    `request.newBuilder()`; a new `Request.Builder()` drops its `Fetch`.
  - Page images (GETs from `getImageRequest` without a `Fetch`) and the covers the app loads are sent with
    `imageFetch`, `Fetch.IMAGE` by default; override it with `Fetch.NONE` to send them as built. The app's covers are
    recognised as GETs with `Cache-Control: no-store` and no `Fetch`, so don't put that on your own requests without
    one.
  - Headers a request already has are kept, fetch metadata and `Origin` the source sets itself included; `Origin` is
    otherwise added where browsers send one (requests other than GET and HEAD, cross-origin XHRs). `from` replaces the `Referer`, also on each redirect.
- **Filter fetching:** if a source needs to fetch its filter options from the network, set
  `supportsFilterFetching = true`, implement `fetchFilterData()` (returns the raw filter data as a
  `JsonElement`, called on a background coroutine, attempted up to 3 times total on failure, and
  cached to disk for 3 days), and implement `getFilterList(data: JsonElement?)` (pure, synchronous - build a
  `FilterList` from cached data, `null` on first launch or if fetching failed/hasn't completed yet).

#### Main class key variables

> [!IMPORTANT]
> Since `source {}` blocks are required, these fields are generated and injected automatically by KSP.
> `id`, `lang`, and `versionId` are strictly owned by the DSL/codegen; overriding or declaring any of them in a `KeiSource` class throws fatal KSP compiler errors.
> `id`, `lang`, and `versionId` must be configured in the `source { ... }` block in `build.gradle.kts`.
> You can access `name`, `baseUrl`, `lang`, and `id` within your class (as they are part of the `HttpSource` contract), but **you must not declare or override them manually**.

| Field       | Description                                                                                                                                                     |
|-------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `name`      | Name displayed in the "Sources" tab in the app. Configured in `source { name = ... }`.                                                                         |
| `baseUrl`   | Base URL of the source without any trailing slashes. Configured in `source { baseUrl = ... }`.                                                                |
| `lang`      | An ISO 639-1 compliant language code. Configured in `source { lang = ... }`. Strictly owned by DSL; do not declare or override.                                |
| `id`        | Identifier of your source. Owned by the `source {}` DSL - derived via a hash of `name + lang + versionId` unless set explicitly there. Only set it explicitly in the `source {}` block (never in the source class) when renaming a source or preserving an existing autogenerated ID - see [Renaming existing sources](#renaming-existing-sources). |
| `versionId` | Version salt used for generating source ID. Owned by `source { versionId = ... }` in `build.gradle.kts`. Do not declare or override in the source class.     |

### HTML and Image Processing

- **Parsing partial HTML:** If an API returns a JSON response containing an HTML string, use `Jsoup.parseBodyFragment(html, baseUrl)` instead of `Jsoup.parse(html)`. Passing the `baseUrl` ensures that `abs:href` and `absUrl()` correctly resolve relative links.

- **Formatting Chapter Numbers:** Do not write custom `DecimalFormat` logic solely to remove trailing zeros from float chapter numbers. Instead, use `.toString().removeSuffix(".0")`.

- **Generating Page lists:** The app ignores the `index` passed to the `Page` object, but you must ensure the list itself is sorted correctly according to the source. You can use Kotlin's `mapIndexed` to easily instantiate `Page` objects, or rely on the index provided by the source API if available:

  ```kotlin
  return document.select(".pages img").mapIndexed { index, img ->
      Page(index, imageUrl = img.attr("abs:src"))
  }
  ```

- **Memory-efficient Image Interceptors:** When implementing interceptors for descrambling, stitching, or decrypting images, avoid loading the entire image into a `ByteArray`, as this can cause `OutOfMemoryError` on low-end devices. Prefer stream-based processing:

  - **Read:** Use `response.body.byteStream()` with `BitmapFactory.decodeStream()` to decode images directly from the stream.
  - **Write:** Write the processed bitmap into an Okio `Buffer` via `output.outputStream()` and convert it using `asResponseBody(mediaType)`.
  - **Decryption:** Use Okio's `cipherSource` extension for stream-based decryption rather than decrypting a full byte array in memory.
  - Note: `readByteArray()` should generally be avoided here because it forces full in-memory buffering of the image. Streaming directly keeps memory usage lower and more stable.
  - Always wrap network responses in `response.use { ... }` to ensure the response body is properly closed and memory leaks are prevented.
  - If applicable, call `bitmap.recycle()` after use to free native memory early.

- **Do not manually check for Cloudflare:** Do not manually check for Cloudflare challenges (e.g., checking for "Just a moment..." text) in `parse` methods. The app handles this before calling the parser.
- **Prefer stable selectors:** Avoid relying on volatile auto-generated CSS class names (e.g., `styles_Card__jN8og`) or complex regex for parsing. Prefer stable structural selectors.
- **Use `ownText()` to avoid mutation:** To get text from an element without including text from its children, use `.ownText()`. This avoids the need to select and remove child elements (`.select().remove()`) or mutate the document.
- **Parse status using `.lowercase()`:** When comparing strings for status parsing (e.g., `contains("ongoing")`), prefer calling `.lowercase()` on the source string once instead of using `ignoreCase = true` on multiple `contains` checks.

### Extension call flow

This section walks through the app-level behavior (pagination, caching, mandatory fields, etc.)
behind each `KeiSource` method - see [KeiSource](#keisource) for the method signatures themselves.

#### Popular Manga

a.k.a. the Browse source entry point in the app (invoked by tapping on the source name).

- The app calls `getPopularMangaList` which should return a `MangasPage` containing the first batch of
  found `SManga` entries.
  - This method supports pagination. When user scrolls the manga list and more results must be fetched,
      the app calls it again with increasing `page` values (starting with `page=1`). This continues while
      `MangasPage.hasNextPage` is passed as `true` and `MangasPage.mangas` is not empty.
- To show the list properly, the app needs `url`, `title` and `thumbnail_url`. You **must** set them
  here. The rest of the fields could be filled later (refer to Manga Details below).

#### Latest Manga

a.k.a. the Latest source entry point in the app (invoked by tapping on the "Latest" button beside
the source name).

- Enabled if `supportsLatest` is `true` for a source (defaults to `true` on `KeiSource`; set it to
  `false` if the source has no separate latest listing).
- Similar to popular manga, but should be fetching the latest entries from a source via
  `getLatestMangaList`.

#### Manga Search

- When the user searches inside the app, `getSearchMangaList` will be called and the rest of the
  flow is similar to what happens with `getPopularMangaList`.
  - If search functionality is not available, return `MangasPage(emptyList(), false)`.
  - If the query itself is a URL, `getMangaByUrl` is called instead - see [KeiSource](#keisource).
- `getFilterList` will be called to get all filters and filter types.

##### Filters

The search flow has support for filters that can be added to a `FilterList` inside the `getFilterList`
method. When the user changes the filters' state, they are passed into `getSearchMangaList` as its
`filters` parameter, and can be iterated to build the request (by getting the `filter.state` value,
where the type varies depending on the `Filter` used). You can check the [filter types available in Filter.kt](https://github.com/mihonapp/mihon/blob/main/source-api/src/commonMain/kotlin/eu/kanade/tachiyomi/source/model/Filter.kt)
and in the table below.

| Filter             | State type  | Description                                                                                                                                                              |
|--------------------|-------------|--------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `Filter.Header`    | None        | A simple header. Useful for separating sections in the list or showing any note or warning to the user.                                                                  |
| `Filter.Separator` | None        | A line separator. Useful for visual distinction between sections.                                                                                                        |
| `Filter.Select<V>` | `Int`       | A select control, similar to HTML's `<select>`. Only one item can be selected, and the state is the index of the selected one.                                           |
| `Filter.Text`      | `String`    | A text control, similar to HTML's `<input type="text">`.                                                                                                                 |
| `Filter.CheckBox`  | `Boolean`   | A checkbox control, similar to HTML's `<input type="checkbox">`. The state is `true` if it's checked.                                                                    |
| `Filter.TriState`  | `Int`       | A enhanced checkbox control that supports an excluding state. The state can be compared with `STATE_IGNORE`, `STATE_INCLUDE` and `STATE_EXCLUDE` constants of the class. |
| `Filter.Group<V>`  | `List<V>`   | A group of filters (preferentially of the same type). The state will be a `List` with all the states.                                                                    |
| `Filter.Sort`      | `Selection` | A control for sorting, with support for the ordering. The state indicates which item index is selected and if the sorting is `ascending`.                                |

All control filters can have a default state set. It's usually recommended, if the source has filters
to make the initial state match the popular manga list. This way, when the user opens the filter sheet
the state accurately represents the currently displayed manga.

The `Filter` classes can also be extended, so you can create new custom filters like the `UriPartFilter`:

```kotlin
open class UriPartFilter(displayName: String, private val vals: Array<Pair<String, String>>) :
    Filter.Select<String>(displayName, vals.map { it.first }.toTypedArray()) {
    fun toUriPart() = vals[state].second
}
```

#### Manga Details

- When a user taps on a manga, `fetchMangaUpdate` is called (with `fetchDetails`/`fetchChapters` set
  according to what's needed) and the results are cached.
  - A `SManga` entry is identified by its `url`.
- `fetchDetails = true` asks for updated manga details.
  - `SManga.initialized` tells the app whether details need fetching. You do not need to set it
      yourself: `getMangaUpdate` (the `final` wrapper around `fetchMangaUpdate`) always sets it to
      `true` on the returned manga.
  - `SManga.genres` is the list of genres, in the site's order.
  - `SManga.status` is an "enum" value. Refer to [the values in the `SManga` companion object](https://github.com/tachiyomiorg/extensions-lib/blob/8240b5cfecbd281bc737ac159ea7d4e5825ed3df/library/src/main/java/eu/kanade/tachiyomi/source/model/SManga.kt#L26).
  - Backups store nearly all known manga fields (author, genre, description, thumbnail, chapters,
      etc.), not just `url`/`title` - restoring a backup writes that stored data straight into the
      local library without a fresh network fetch. Fill in every field you can during
      `fetchMangaUpdate` (details), since there's no guarantee of another automatic re-fetch beyond
      a manual Swipe-to-Refresh.
  - If a `SManga` is cached, details are only re-fetched when the user performs a manual update
      (Swipe-to-Refresh).
- `fetchChapters = true` asks for the chapter list.
  - **The list should be sorted descending by the source order**.
- `getMangaUrl` is called when the user taps "Open in WebView". It defaults to `baseUrl + manga.url`;
  only override it if that doesn't already resolve to the manga's page on the website. In practice
  this is common, since `SManga.url` is recommended to hold just an ID/slug rather than a full
  relative path - override to build the real URL from it (e.g. `"$baseUrl/manga/${manga.url}"`).

#### Chapter

- `SChapter.date_upload` is the [UNIX Epoch time](https://en.wikipedia.org/wiki/Unix_time)
  **expressed in milliseconds**.
  - If you do not pass `SChapter.date_upload` and leave it at zero, the app will use the default date
      instead, but it is recommended to fill it if available.
  - Use the `keiyoushi.utils` date helpers described in
      [Date parsing - `tryParse` helpers](#date-parsing---tryparse-helpers) to convert the source's
      date format into epoch milliseconds - they already return `0L` on failure, so no extra
      `runCatching`/fallback handling is needed on your end.
  - If parsing fails, return `0L` so the app uses the default date
      instead.
  - The app will overwrite the dates of existing chapters **UNLESS** `0L` is returned.
  - If the source only provides the manga's update date, assign it to the latest chapter only.

- `getChapterUrl` is called when the user taps "Open in WebView" in the reader. Like `getMangaUrl`,
  it defaults to `baseUrl + chapter.url`; override it only when that doesn't resolve to the chapter's
  page on the website.

#### Chapter Pages

- When a user opens a chapter, `getPageList(chapter)` is called and should return the full list of
  `Page`s directly - fetch and parse the page data in this same suspend function.
- If a page's `imageUrl` isn't known upfront, leave `Page.imageUrl` empty; while the chapter is open
  in the reader or being downloaded, `getImageUrl(page)` is then called lazily to resolve it. This is
  a plain `suspend fun String` - make your request with `client` (see
  [HTTP requests](#http-requests---okhttpclientget--post--put--head)) and return the URL directly; there's no
  separate request/parse split to override, and you don't need to override `getImageUrl` at all if
  every `Page.imageUrl` is already filled by `getPageList`.
- If the source provides all `Page.imageUrl` values directly, you can fill them and leave `Page.url`
  empty. When set, `Page.url` and `Page.imageUrl` must be absolute URLs. `Page.url` may be empty if `imageUrl` is already filled.
- The list of `Page`s should be returned already sorted; the `index` field is ignored.
- If you need to pass additional data to the image fetcher, pass it as a URL fragment on `Page.url` (e.g., `url + "#data"`). OkHttp does not send fragments to the server, so there is no need to strip it afterward. For manga- or chapter-level metadata, use `memo` instead (see below).

### Misc notes

- **Passing state via `memo` instead of URL fragments:** Instead of hacking URL fragments (`#data`) into `SManga.url` or `SChapter.url` to preserve internal IDs or metadata (which corrupts URLs and breaks when URLs are stripped or parsed), use the `memo: JsonObject` property on `SManga` and `SChapter`. You can attach structured JSON via `buildJsonObject { put("key", value) }` during search or popular listings, and read it back cleanly in `fetchMangaUpdate`, `getChapterList`, or `getPageList` via `manga.memo["key"]?.stringOrNull` or `chapter.memo["key"]?.stringOrNull`. URL fragments should only be used on `Page.url` to pass transient parameters to OkHttp image interceptors:

  ```kotlin
  import keiyoushi.utils.stringOrNull
  import kotlinx.serialization.json.buildJsonObject
  import kotlinx.serialization.json.put

  // Setting memo when building SManga or SChapter:
  val manga = SManga.create().apply {
      url = "/manga/$slug"
      title = titleText
      memo = buildJsonObject {
          put("internal_id", id)
      }
  }

  // Reading memo back in fetchMangaUpdate, getChapterList, or getPageList:
  val internalId = manga.memo["internal_id"]?.stringOrNull
  ```
- **Use `asJsoup()`:** Instead of manually reading the response body and parsing it with Jsoup (`Jsoup.parse(response.body.string())`), use the built-in extension function: `response.asJsoup()` (`import keiyoushi.utils.asJsoup`), which streams the body and closes the response when done.
- **Jsoup `.text()` is already trimmed:** Calling `element.text().trim()` is redundant because Jsoup automatically normalizes and trims whitespace. Just use `element.text()`.
- **Omit default `joinToString` separator:** The default separator for `joinToString` is already `", "`. Do not pass it explicitly. Use `joinToString { it.text() }` instead of `joinToString(", ") { it.text() }`, and `joinToString()` instead of `joinToString(", ")`.
- **Use named parameters for `Page`:** When instantiating `Page` objects, use the named parameter for the image URL: `Page(index, imageUrl = url)` instead of passing an empty string as the second argument (`Page(index, "", url)`).
- **Don't override `getImageUrl` unnecessarily:** Only override it if some pages need their image URL resolved lazily (see [Chapter Pages](#chapter-pages)). If `getPageList` already fills in every `Page.imageUrl`, leave it alone - there's no unused method to stub out or throw from.
- **Cache Regex instances:** Define `Regex` instances at the class level or in a `companion object` so they aren't recompiled on every method call.
- **Don't cache large data in memory:** Do not hold on to large or unbounded data (e.g. a fetched manga list, parsed DTOs, an entire chapter's page list) in a top-level/class-level `var`/`val`. A source instance is long-lived for the app's lifetime, so anything stored there stays resident and never gets garbage collected. Re-fetch or re-derive the data instead; if a single value genuinely needs caching (e.g. a small auth token), scope it narrowly and keep it small.
- **Do not hardcode `User-Agent`:** Unless absolutely necessary (e.g., to bypass Cloudflare/protection, or to retrieve a specific mobile layout/different selectors), do not hardcode a specific `User-Agent`. Calling `super.headersBuilder()` already provides the app's default User-Agent.
- **Use `buildString { }`:** When building descriptions or dynamic strings, use Kotlin's `buildString { ... }` instead of manually instantiating a `StringBuilder()`.
- **Media Types:** `application/json` is intrinsically UTF-8. Avoid using `application/json; charset=utf-8`. Prefer helper functions like `toJsonRequestBody()` instead of manually specifying media types (e.g., `"application/json".toMediaType()`).
- **`setUrlWithoutDomain()` already URL-encodes spaces:** It replaces literal spaces with `%20` internally before parsing the URL, so you do not need to encode them yourself. Other invalid URI characters, however, make it silently fall back to the full original URL (domain included) instead of stripping it - double-check unusual scraped URLs so a malformed one doesn't silently defeat future domain migrations.
- **Manga/chapter URLs:** Prefer storing just the ID or slug in `SManga.url` and `SChapter.url`. Storing the relative URL with `setUrlWithoutDomain()` is also acceptable. Avoid absolute URLs to make future domain migrations easier.
- **Separate custom headers:** When adding custom headers to a request (e.g., for AJAX endpoints), avoid building them inline within a `client.get`/`client.post` call. Instead, assign the modified headers to a separate variable or define them as a class-level property. This improves readability and allows for reuse across multiple requests.
- **Configurable sources:** By implementing `ConfigurableSource`, you can add settings backed by `SharedPreferences`.
- **Code organization:** For readability, group related methods together in your extension class (e.g., all popular manga methods, then all latest manga methods, then search methods, and so on). A logical ordering like Popular → Latest → Search → Details → Chapters → Pages → Filters → Utilities makes the class easier to navigate and maintain without needing explicit section header comments.
- **DTO extensions:** Move mapping extensions for DTOs (like `fun MyDto.toSManga()`) into the DTO file itself to keep the main source class clean.

### Advanced Extension features

#### Extension logic and app features

- **Mandatory fields:** A manga's `title` and `url` are **mandatory**. A chapter's `name` is also mandatory, though generic values like `"Chapter"` are acceptable for sources providing only a single chapter (e.g., gallery sources). Do not provide generic fallbacks like `"Untitled"`, `"Unknown"`, or empty strings if the site fails to provide a title or URL, as this breaks downloads and library management.
  Prefer failing loudly (e.g., throwing an exception or using `!!`) so broken selectors are detected early. Silent fallbacks or empty values can hide issues and make debugging harder. If a mandatory field is missing, it is better to throw an exception or skip the entry entirely.
- **Optional fields:** For all other fields, prefer safe calls (`?.`) and avoid the non-null assertion (`!!`). Missing data like thumbnails or descriptions should not crash the parsing process. Consider using Kotlin's `mapNotNull` when parsing lists of elements so that if a single item fails, the rest of the list can still load successfully.
- **Extension `name` field:** Do not add a language suffix or other qualifier to `name` (e.g., `"MySite EN"`). The app already groups sources by language.
- **`supportsLatest` convention:** If a source only has the latest listing, use that for the popular listing and set `supportsLatest = false`.
- **When to bump `source { versionId = ... }`:** The `versionId` field in the `source {}` block dictates how the source's ID is auto-computed. **Only bump it if the source's URL structure fundamentally changes** (e.g., old manga URLs no longer work and there is no way to create a redirect). Bumping this forces all users to re-migrate their bookmarks.
- **Self-hosted sources:** If you are adding a source for a self-hosted server (e.g., StashApp, Komga, Suwayomi), implement the `UnmeteredSource` interface in your class. This tells the app not to apply standard rate-limiting to the user's local server.
- **Preference listeners:** When implementing `ConfigurableSource`, you do not need to manually save values inside `setOnPreferenceChangeListener`. The Android preference framework saves the value to `SharedPreferences` automatically.
- **Update Strategy:** For gallery sources or sources where entries are completed upon upload, set `update_strategy = UpdateStrategy.ONLY_FETCH_ONCE` to prevent unnecessary update checks.
- **Preserving Source ID:** If you change a source's `name` or `lang`, its auto-generated `id` changes, disconnecting existing users' libraries. To prevent this, set `id` explicitly to the old value (found in `index.json`) in the `source {}` block in `build.gradle.kts`. Do NOT override `id` in your source class, as doing so throws a fatal KSP compiler error. See [Renaming existing sources](#renaming-existing-sources).
- **Avoid hardcoded host checks:** When checking URLs in deep links or search overrides, avoid hardcoding the host string (e.g., `queryUrl.host == "site.com"`). This breaks if mirrors are added. Prefer dynamically checking against the source's `baseUrl`.
- **Empty Lists vs. Exceptions:** If `getPageList` or the chapter list from `fetchMangaUpdate` finds no items (e.g., a locked or empty chapter), return `emptyList()` instead of throwing a hardcoded exception. The app will display a localized error message.
- **Keep comments concise and preferably in English:** We recommend writing code comments and KDocs in English to make them accessible to all contributors. Additionally, avoid verbose, redundant, or AI-generated comments explaining obvious code. Keep the code clean and self-documenting.

#### Configurable Sources and Preferences

- **Base URL and Mirrors:** Custom base URLs and mirror selectors are generated automatically by the `baseUrl { mirrors(...) }` and `baseUrl { custom(...) }` DSL blocks in `build.gradle.kts`. **Do not** implement these manually using `SharedPreferences` or `ListPreference`, as the KSP codegen handles preference migration, index coercion, and property overriding automatically.
- **Other preferences:** For other custom settings (like image quality or language), implement the `ConfigurableSource` interface and use the `getPreferences()` or `getPreferencesLazy()` helpers to manage your settings.

#### URL intent filter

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

On `KeiSource` (`libVersion = "1.6"`), simply implement `getMangaByUrl`. It returns the manga with its details,
which `KeiSource` marks `initialized`:

```kotlin
import keiyoushi.source.model.SManga
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
    if (url.host != baseUrl.toHttpUrl().host) return null
    val id = url.pathSegments.getOrNull(1) ?: return null
    val manga = SManga.create().apply { this.url = "/manga/$id" }
    return fetchMangaUpdate(manga, emptyList(), fetchDetails = true, fetchChapters = false).manga()
}
```

`KeiSource.getSearchManga` automatically detects when the query is a URL and invokes `getMangaByUrl(url)` without executing keyword search logic.

> [!NOTE]
> Avoid checking for hardcoded host strings (e.g., `url.host == "site.com"`). Prefer dynamically comparing against the source's `baseUrl` to maintain mirror and custom URL support.


To test whether the URL intent filter is working as expected, use the `adb` command below:

```bash
adb shell am start -d "<your-link>" -a android.intent.action.VIEW
```

#### Update strategy

In some cases, titles in a source always have the same chapter list (i.e., they are immutable).
These do not need inclusion in global app updates. Excluding them saves network requests
and prevents unnecessary load on source servers. To change the update strategy of a `SManga`,
use the `update_strategy` field. Description of the current possible values follows:

- `UpdateStrategy.ALWAYS_UPDATE`: Titles marked as always update will be included in the library
  update unless excluded by additional restrictions.
- `UpdateStrategy.ONLY_FETCH_ONCE`: Titles marked as only fetch once are automatically skipped
  during library updates. This is useful for cases where the series is known to be finished and has
  only a single chapter, for example.

If not set, it defaults to `ALWAYS_UPDATE`.

#### Renaming existing sources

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

##### Moving a source to a different directory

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

## Multi-source themes

The `lib-multisrc` directory houses source code useful when multiple source
sites use the same site generator tool (usually a CMS). Their similarity prompts code reuse through inheritance or composition, referred to here as a **theme**.

Themes are provided as libraries within `lib-multisrc`. You can apply a theme to an extension by specifying the `theme` property in its `build.gradle.kts` file.

### Creating a new theme

To create a new theme, set up a new module inside the `lib-multisrc` directory. The structure is similar to a regular extension, but it acts as a base library that other extensions can depend on.

#### Theme directory structure

```console
$ tree lib-multisrc/<theme_name>/
lib-multisrc/<theme_name>/
├── build.gradle.kts
└── src
    └── eu
        └── kanade
            └── tachiyomi
                └── multisrc
                    └── <theme_name>
                        └── <ThemeName>.kt
```

`<theme_name>` should be adapted from the CMS or theme name and can only contain lowercase ASCII letters and digits. Your theme code must be placed in the package `eu.kanade.tachiyomi.multisrc.<theme_name>`.

#### Theme build.gradle.kts

Ensure that your new theme's `build.gradle.kts` file follows this structure:

```kotlin
plugins {
    alias(kei.plugins.multisrc)
}

keiyoushi {
    baseVersionCode = 1
    libVersion = "1.6"
}
```

If the CMS generates URLs with a consistent structure shared by all sites built on it, you can declare deeplinks here as well. Every extension using this theme inherits them automatically:

```kotlin
keiyoushi {
    baseVersionCode = 1
    libVersion = "1.6"

    deeplink {
        path("/manga/..*")
        path("/chapter/..*")
    }
}
```

When no `host()` is specified in a theme `deeplink {}` block, the host is resolved at build time from each individual extension's `baseUrl`, so the same path patterns apply to every site without hardcoding hostnames in the theme.

| Field             | Description                                                                                                                                                                                                                                                              |
|-------------------|--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `baseVersionCode` | The theme's base version code. This must be a positive integer and **incremented** whenever a change is made to the theme implementation that affects the extensions.                                                                                                    |
| `libVersion`      | The extension library version. Must be `"1.6"`, and the theme's main class must extend `KeiSource`. Every extension using the theme inherits this value and must not set its own `libVersion`. |
| `deeplink {}`     | Declares URL deeplink patterns inherited by all extensions using this theme. See [URL intent filter](#url-intent-filter).                                                                                                                                                |

#### Theme main class

The theme's main class (e.g., `<ThemeName>.kt`) contains the default implementation for the source sites. It should be declared as an `abstract class` extending `KeiSource`, allowing individual extensions to inherit and override its properties and methods.

```kotlin
package eu.kanade.tachiyomi.multisrc.example // Replace 'example' with your theme name

import keiyoushi.source.KeiSource

abstract class ExampleTheme : KeiSource() {

    // name, lang, and baseUrl are inherited from KeiSource. They are automatically
    // overridden and injected by the KSP generator via each extension's `source {}`
    // block. Do not declare them in the constructor.

    // Theme default implementation...

}
```

### Using a Theme

To use a theme in your extension, follow the regular extension creation steps and configure `theme` in your `build.gradle.kts`:

```kotlin
// build.gradle.kts
keiyoushi {
    name = "Example" // Replace with your actual source name
    theme = "example" // Replace with your actual theme name
    versionCode = 1
    contentWarning = ContentWarning.NSFW
    libVersion = "1.6" // Must match the theme's own libVersion

    source {
        lang = "en"
        baseUrl = "https://example.com"
    }
}
```

```kotlin
// MySource.kt
package eu.kanade.tachiyomi.extension.en.mysource

import keiyoushi.annotation.Source

@Source
abstract class MySource : ExampleTheme() { // Replace 'ExampleTheme' with your theme name
    // name, lang, id, baseUrl injected automatically
    // override theme defaults as needed
}
```

The final extension version code is automatically calculated during the build as `theme.baseVersionCode + versionCode`.

Because themes are provided as libraries, your extension's main class inherits directly from the theme's base class.

Site-specific overrides, custom functions, or custom icons are implemented directly in your extension's module (`src/<lang>/<mysourcename>`) by overriding the inherited theme properties and functions.

## Running

For local development, use the following run configuration to launch the app directly into the Browse panel.

![Android Studio: Run/Debug Configurations](https://i.imgur.com/6s2dvax.png)

Copy the following into `Launch Flags` for the Debug build of Mihon:

```bash
-W -S -n app.mihon.dev/eu.kanade.tachiyomi.ui.main.MainActivity -a eu.kanade.tachiyomi.SHOW_CATALOGUES
```

For other builds, replace `app.mihon.dev` with the corresponding package IDs:

- Release build: `app.mihon`
- Preview build: `app.mihon.debug`

If the extension builds and runs successfully, the code changes should be ready to test in your local app.

> [!IMPORTANT]
> If you are deploying to Android 11 or higher, enable the `Always install with package manager` option in the run configurations. Otherwise, you might face issues such as Android Studio running an older version of the extension without your modifications.

## Debugging

### Android Debugger

> [!NOTE]
> It is generally recommended to rely on logging instead of the Android Debugger. Using standard logs (like `Log.d` or viewing OkHttp logs) is typically much faster, easier to set up, and sufficient for debugging web scraping logic.

> [!IMPORTANT]
> If you did not **build the main app** from source with **debug enabled** and are using a release or beta APK, you **need a rooted device**.
> If you are using an **emulator**, ensure you choose a profile **without Google Play**.

Follow the steps above for building and running locally if you haven't already. Debugging will not work if you did not follow those steps.

You can leverage the Android Debugger to add breakpoints and step through your extension while debugging.

You _cannot_ simply use Android Studio's `Debug 'module.name'`; this will likely result in an
error while launching.

Instead, once you've built and installed your extension on the target device, use
`Attach Debugger to Android Process` to start debugging the app.

Inside the `Attach Debugger to Android Process` window, once the app is running on your device and `Show all processes` is checked, you should be able to select `app.mihon.dev` and press OK.

![Android Studio: Choose Process](https://i.imgur.com/SUhdB52.png)

### Logs

You can also elect to rely on logs printed from your extension, which
show up in the [`Logcat`](https://developer.android.com/studio/debug/am-logcat) panel of Android Studio.

### Inspecting network calls

One of the easiest ways to inspect network issues (such as HTTP errors 404, 429, no chapter found, etc.)
is to use the [`Logcat`](https://developer.android.com/studio/debug/am-logcat) panel of Android Studio
and filter by the `OkHttpClient` tag.

To check the calls made by OkHttp, you must enable verbose logging in the app; it is not enabled by default. To enable it, go to More → Settings → Advanced → Verbose logging. Afterward, restart the app.

Inspecting the Logcat allows you to see the call flow and is sufficient in most
cases. Alternatively, you can use an external tool like `mitmproxy`.
For that, refer to the subsequent sections.

On newer Android Studio versions, you can use the built-in Network Inspector inside the
App Inspection tool window. This feature provides a GUI to inspect the requests made in the app.

To use it, follow the [official documentation](https://developer.android.com/studio/debug/network-profiler)
and select the app's package name in the process list.

### Using external network inspecting tools

If you want a deeper look into the network flow, such as inspecting the request and response bodies,
you can use an external tool like `mitmproxy`.

#### Set up your proxy server

We are going to use [mitmproxy](https://mitmproxy.org/), but you can replace it with any other Web
Debugger (e.g., Charles, Burp Suite, Fiddler). To install and execute, follow the commands below.

> [!WARNING]
> Do NOT use `sudo pip` to install `mitmproxy`. Follow the [official installation methods](https://docs.mitmproxy.org/stable/overview-installation/).

After installing it, you can run `mitmweb` to open the web interface.

Alternatively, use the Docker image:

```bash
$ docker run --rm -it -p 8080:8080 \
    -p 127.0.0.1:8081:8081 \
    --web-host 0.0.0.0 \
    mitmproxy/mitmproxy mitmweb
```

After installing and running, open your browser and navigate to <http://127.0.0.1:8081>.

#### OkHttp proxy setup

Since most manga sources use HTTPS, we must disable SSL verification to use the web debugger.

> [!CAUTION]
> The following code disables certificate and hostname verification. Use it **only** in a local debug build, **never** submit it as production source code, and **remove it** before opening a Pull Request.

For that, add this code inside your source class:

```kotlin
package eu.kanade.tachiyomi.extension.en.mysource

import android.annotation.SuppressLint
import keiyoushi.annotation.Source
import keiyoushi.source.KeiSource
import okhttp3.OkHttpClient
import java.net.InetSocketAddress
import java.net.Proxy
import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

@Source
abstract class MySource : KeiSource() {
    private fun OkHttpClient.Builder.ignoreAllSSLErrors(): OkHttpClient.Builder {
        val naiveTrustManager = @SuppressLint("CustomX509TrustManager")
        object : X509TrustManager {
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
            override fun checkClientTrusted(certs: Array<X509Certificate>, authType: String) = Unit
            override fun checkServerTrusted(certs: Array<X509Certificate>, authType: String) = Unit
        }

        val insecureSocketFactory = SSLContext.getInstance("TLSv1.2").apply {
            val trustAllCerts = arrayOf<TrustManager>(naiveTrustManager)
            init(null, trustAllCerts, SecureRandom())
        }.socketFactory

        sslSocketFactory(insecureSocketFactory, naiveTrustManager)
        hostnameVerifier { _, _ -> true }
        return this
    }

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder =
        ignoreAllSSLErrors()
            .proxy(Proxy(Proxy.Type.HTTP, InetSocketAddress("10.0.2.2", 8080)))
}
```

Note: `10.0.2.2` is usually the address of your loopback interface in the Android emulator. If
the app tells you that it's unable to connect to 10.0.2.2:8080, you will likely need to change it
(the same if you are using a hardware device).

If all went well, you should see all requests and responses made by the source in the web interface
of `mitmweb`.

## Building

APKs can be created in Android Studio via `Build > Build Bundle(s) / APK(s) > Build APK(s)` or
`Build > Generate Signed Bundle / APK`.

If you decide to build the APK from the command line, use the following
command:

```console
// For a single apk, use this command
$ ./gradlew :src:<lang>:<source>:assembleDebug
```

Before committing or linting, format all Kotlin files and Gradle scripts to match repository standards:

```console
$ ./gradlew spotlessApply
```

As a final check before submitting, run release lint on every Android module you touched:

```console
$ ./gradlew :src:<lang>:<source>:lintRelease
```

Run lint directly on shared modules, such as
`./gradlew :lib-multisrc:<theme>:lintRelease` or `./gradlew :lib:<name>:lintRelease`.
Linting only an extension that depends on a shared module does not reliably report issues in the
dependency itself. If you explicitly changed `core/`, run `./gradlew :core:lintRelease` as well.

## Submitting the changes

When you feel confident about your changes, submit a new Pull Request for review. We encourage following a [GitHub Standard Fork & Pull Request Workflow](https://gist.github.com/Chaser324/ce0505fbed06b947d962); avoid committing directly to `main` and always create a new branch for your changes.

If you prefer using Git GUI-based tools, refer to [this guide](https://learntodroid.com/how-to-use-git-and-github-in-android-studio/)
about Git integration in Android Studio. Specifically, check the "How to Contribute to an Existing
Git Repository in Android Studio" section.

> [!IMPORTANT]
> Ensure you have generated the extension icon using the Icon Generator tool in the [Tools](#tools)
> section. The icon **must follow the pattern** adopted by all extensions: a square with rounded
> corners. Remove the generated `web_hi_res_512.png`.

Please **test your changes by compiling through Android Studio** before submitting. Untested PRs will not be merged. Also, ensure you follow the PR checklist in the PR body field when creating a new PR; it is provided below for reference.

### Pull Request checklist

- Updated `versionCode` value in `build.gradle.kts`
- Updated `baseVersionCode` in `build.gradle.kts` (if updated multisrc theme code)
- Referenced all related issues in the PR body (e.g. "Closes #xyz")
- Set the `contentWarning` configuration in `build.gradle.kts` appropriately
- Have not changed source names
- Have explicitly kept the `id` if a source's name or language were changed
- Have tested the modifications by compiling and running the extension through Android Studio
- Have removed `web_hi_res_512.png` when adding a new extension
- This PR is AI-assisted, I have reviewed the changes manually and confirmed they are not slop
