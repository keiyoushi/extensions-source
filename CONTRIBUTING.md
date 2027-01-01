# Contributing

How to write and submit a Keiyoushi extension. Report problems with this guide in a
[Meta Issue](https://github.com/keiyoushi/extensions-source/issues/new?assignees=&labels=Meta+request&template=06_request_meta.yml)
or fix them in a Pull Request.

## Guides

| Guide                                                           | Covers                                                                                                 |
|-----------------------------------------------------------------|--------------------------------------------------------------------------------------------------------|
| [Setup](docs/setup.md)                                          | Tools, cloning, loading a subset of modules, running, building                                         |
| [Extension module](docs/extension-module.md)                    | `ext-bootstrap.py`, file layout, `build.gradle.kts`, `source {}`, `baseUrl` modes, deeplinks, renaming |
| [KeiSource](docs/keisource.md)                                  | The methods a source implements, their defaults and request helpers                                    |
| [Libraries and dependencies](docs/libraries.md)                 | Using and creating libs, the Keiyoushi Runtime, extra dependencies                                     |
| [Multi-source themes](docs/themes.md)                           | Creating and using a theme                                                                             |
| [Debugging](docs/debugging.md)                                  | Debugger, logs, inspecting requests through a proxy                                                    |
| [API reference](https://keiyoushi.github.io/extensions-source/) | KDoc of `core` and `lib/*`                                                                             |

## Getting help

- Ask in the `#programming` channel of [the Discord server](https://discord.gg/3FbCpdKbdY).
- Existing extensions show features and techniques this guide doesn't cover.

## Writing an extension

Scaffold the module with [ext-bootstrap.py](docs/extension-module.md#using-ext-bootstrappy) and read a few existing
extensions first. This section holds the rules every extension follows; the how-tos and references are in `docs/`.

### Versioning

Every PR that changes an extension in a way users notice must leave that extension's final version code at
exactly the one on `main` + 1. Check the final version code, not the field you edited:

- A new extension starts at `versionCode = 0`.
- Several commits in one PR still add up to a single increment.
- The final version code of a themed extension is `theme.baseVersionCode + versionCode`. If the PR also increments
  the theme's `baseVersionCode`, that already makes every extension using it `main` + 1, so leave their own
  `versionCode` as is.
- Changes that do not affect users, such as making a private function public, need no increment.

### Source declaration

Sources are registered through `source {}` blocks in `build.gradle.kts`, combined with the `@Source` annotation on your source class. The build system uses KSP to generate an entry-point subclass (`keiyoushi.source.Generated`) that automatically injects `name`, `lang`, `id`, and `baseUrl`; you no longer need to declare them manually in Kotlin.
The DSL is in [Declare sources in build.gradle.kts](docs/extension-module.md#declare-sources-in-buildgradlekts).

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

Sources must extend `KeiSource`, never `HttpSource` directly; the build fails otherwise - see [Extension main class](#extension-main-class) for details.

### Core dependencies

#### lib tools

The `lib/` directory contains reusable Gradle modules that solve common problems shared across
multiple extensions, such as image descrambling, JavaScript deobfuscation, and more. Before
implementing something from scratch, check whether an existing lib already covers your
use case. Each lib is documented in KDoc, published with `core` as the [API reference](https://keiyoushi.github.io/extensions-source/).

#### Available libs

| Module                                                                                                    | Description                                                                             |
|-----------------------------------------------------------------------------------------------------------|-----------------------------------------------------------------------------------------|
| [`lib-aessiv`](https://github.com/keiyoushi/extensions-source/tree/main/lib/aessiv)                       | AES-SIV, AES-GCM-SIV, AEGIS, (X)ChaCha20/XSalsa20-Poly1305 and AES-CBC-HMAC decryption  |
| [`lib-cronet`](https://github.com/keiyoushi/extensions-source/tree/main/lib/cronet)                       | Sends requests through the device's Cronet, for Chrome's TLS and HTTP/2                 |
| [`lib-dataimage`](https://github.com/keiyoushi/extensions-source/tree/main/lib/dataimage)                 | Decodes base64 `data:image` strings into mock URLs that OkHttp can handle               |
| [`lib-e4p`](https://github.com/keiyoushi/extensions-source/tree/main/lib/e4p)                             | Decodes and decrypts E4P-format manga page archives (TIFF/XEBP)                         |
| [`lib-ece`](https://github.com/keiyoushi/extensions-source/tree/main/lib/ece)                             | RFC 8188 `aes128gcm` decryption, HKDF key derivation, and P-256 raw point helpers       |
| [`lib-i18n`](https://github.com/keiyoushi/extensions-source/tree/main/lib/i18n)                           | Internationalization helper (`Intl`) for multi-language UI strings in extensions        |
| [`lib-imagedecoder`](https://github.com/keiyoushi/extensions-source/tree/main/lib/imagedecoder)           | Decodes images to a `Bitmap` with the host app's decoder (AVIF, JPEG XL, HEIF)          |
| [`lib-lzstring`](https://github.com/keiyoushi/extensions-source/tree/main/lib/lzstring)                   | LZ-String decompression and compression                                                 |
| [`lib-publus`](https://github.com/keiyoushi/extensions-source/tree/main/lib/publus)                       | Handles Publus DRM-protected reader decryption, unscrambling, and page loading          |
| [`lib-rar`](https://github.com/keiyoushi/extensions-source/tree/main/lib/rar)                             | Lists the files of a remote RAR or CBR and reads them one at a time                     |
| [`lib-speedbinb`](https://github.com/keiyoushi/extensions-source/tree/main/lib/speedbinb)                 | Processes, decrypts, and descrambles SpeedBinb reader payloads                          |
| [`lib-synchrony`](https://github.com/keiyoushi/extensions-source/tree/main/lib/synchrony)                 | JavaScript deobfuscation via the Synchrony engine (QuickJS sandbox)                     |
| [`lib-textinterceptor`](https://github.com/keiyoushi/extensions-source/tree/main/lib/textinterceptor)     | Renders plain text or HTML as a PNG image page                                          |
| [`lib-unpacker`](https://github.com/keiyoushi/extensions-source/tree/main/lib/unpacker)                   | Unpacks Dean Edwards-packed JavaScript; substring extraction helpers                    |
| [`lib-webviewpatch`](https://github.com/keiyoushi/extensions-source/tree/main/lib/webviewpatch)           | Drops WebView's X-Requested-With, turns on its missing web APIs (Keiyoushi Runtime)     |

> [!NOTE]
> The table above highlights the most commonly used libraries. Check the `lib/` directory for the full list of available modules and their source files.

#### keiyoushi.utils (core utilities)

`core` is on every extension's classpath; its helpers replace hand-rolled equivalents. Each symbol's KDoc is its
reference, also published as the [API reference](https://keiyoushi.github.io/extensions-source/).

| Need                            | Use                                                                                                 | In                                                                                                    |
|---------------------------------|-----------------------------------------------------------------------------------------------------|-------------------------------------------------------------------------------------------------------|
| Send a request                  | `client.get` / `post` / `put` / `head` / `call`                                                     | [`network/OkHttp.kt`](core/src/main/kotlin/keiyoushi/network/OkHttp.kt)                               |
| Match a browser's headers       | `Fetch`, `Fetch.XHR.from(url)`                                                                      | [`network/BrowserRequests.kt`](core/src/main/kotlin/keiyoushi/network/BrowserRequests.kt)             |
| Throttle requests               | `rateLimit`                                                                                         | [`network/RateLimit.kt`](core/src/main/kotlin/keiyoushi/network/RateLimit.kt)                         |
| Add cookies                     | `addCookie`                                                                                         | [`network/Cookie.kt`](core/src/main/kotlin/keiyoushi/network/Cookie.kt)                               |
| JSON                            | `parseAs`, `toJsonString`, `toJsonRequestBody`, `toJsonElement`                                     | [`utils/Json.kt`](core/src/main/kotlin/keiyoushi/utils/Json.kt)                                       |
| Untyped JSON                    | `get`, `obj`, `array`, `string` / `stringOrNull`, …                                                 | [`utils/JsonElement.kt`](core/src/main/kotlin/keiyoushi/utils/JsonElement.kt)                         |
| GraphQL                         | `graphQLBody`, `graphQLGet`, `parseGraphQLAs`, `persistedQueryExtension`, `GraphQLErrorInterceptor` | [`utils/GraphQL.kt`](core/src/main/kotlin/keiyoushi/utils/GraphQL.kt)                                 |
| Protobuf                        | `parseAsProto`, `toRequestBodyProto`, `decodeProto`, `encodeProto`, `decodeProtoBase64`, …          | [`utils/Protobuf.kt`](core/src/main/kotlin/keiyoushi/utils/Protobuf.kt)                               |
| HTML                            | `asJsoup`, `attrOrNull`, `textOrNull`, `ownTextOrNull`, `selectLast`                                | [`utils/Jsoup.kt`](core/src/main/kotlin/keiyoushi/utils/Jsoup.kt)                                     |
| Next.js page data               | `extractNextJs`, `extractNextJsRsc`                                                                 | [`utils/NextJs.kt`](core/src/main/kotlin/keiyoushi/utils/NextJs.kt)                                   |
| Dates                           | `Instant.tryParse`, `tryParseDate`, `tryParseDateTime`, `tryParseZonedDateTime`                     | [`utils/Date.kt`](core/src/main/kotlin/keiyoushi/utils/Date.kt)                                       |
| Descriptions (Markdown)         | `MarkdownDescription.Builder`, `toMarkdown`, `escapeMarkdown`, `ratingStars`                        | [`utils/Markdown.kt`](core/src/main/kotlin/keiyoushi/utils/Markdown.kt)                               |
| Manga language tags             | `languageTag`, `comicTypeLanguage`, `countryLanguage`, `toMangaLanguage`                            | [`utils/Language.kt`](core/src/main/kotlin/keiyoushi/utils/Language.kt)                               |
| Tracker ids from links          | `toTrackers`                                                                                        | [`utils/Trackers.kt`](core/src/main/kotlin/keiyoushi/utils/Trackers.kt)                               |
| View, like and follower counts  | `parseCount`                                                                                        | [`utils/Count.kt`](core/src/main/kotlin/keiyoushi/utils/Count.kt)                                     |
| Legacy stored paths             | `getUrlWithoutDomain`                                                                               | [`source/model/UrlWithoutDomain.kt`](core/src/main/kotlin/keiyoushi/source/model/UrlWithoutDomain.kt) |
| Filters                         | `firstInstance`, `firstInstanceOrNull`                                                              | [`utils/Collections.kt`](core/src/main/kotlin/keiyoushi/utils/Collections.kt)                         |
| Preferences                     | `getPreferences`, `getPreferencesLazy`                                                              | [`utils/Preferences.kt`](core/src/main/kotlin/keiyoushi/utils/Preferences.kt)                         |
| Run a page in WebView           | `runWebView`, `runWebViewBlocking`, `getLocalStorage`                                               | [`utils/WebView.kt`](core/src/main/kotlin/keiyoushi/utils/WebView.kt)                                 |
| Turnstile                       | `getTurnstileToken`, `TURNSTILE_AREA`                                                               | [`utils/TurnstileHelper.kt`](core/src/main/kotlin/keiyoushi/utils/TurnstileHelper.kt)                 |
| Imunify360 WebShield page       | `answerWebShield`                                                                                   | [`network/WebShieldInterceptor.kt`](core/src/main/kotlin/keiyoushi/network/WebShieldInterceptor.kt)   |
| Hashes, AES, RC4, XOR, CryptoJS | `md5`, `sha256`, `hmacSha256`, `aesCbc`, `aesDecrypt`, `rc4`, `xor`, `cryptoJsDecrypt`, …           | [`utils/Crypto.kt`](core/src/main/kotlin/keiyoushi/utils/Crypto.kt)                                   |
| XOR-scrambled images            | `XorInterceptor`                                                                                    | [`network/XorInterceptor.kt`](core/src/main/kotlin/keiyoushi/network/XorInterceptor.kt)               |
| Endian integers                 | `readIntLittleEndian`, `writeIntBigEndian`, …                                                       | [`utils/Binary.kt`](core/src/main/kotlin/keiyoushi/utils/Binary.kt)                                   |
| zlib / raw DEFLATE              | `inflate`                                                                                           | [`utils/Inflater.kt`](core/src/main/kotlin/keiyoushi/utils/Inflater.kt)                               |
| JS-compatible seeded random     | `SeedRandom`                                                                                        | [`utils/SeedRandom.kt`](core/src/main/kotlin/keiyoushi/utils/SeedRandom.kt)                           |
| Pages in a remote ZIP           | `zipDirectory`, `readZipEntry`; in interceptors `dataRange`, `rangeSource`, `readEntry`             | [`zip/`](core/src/main/kotlin/keiyoushi/zip)                                                          |
| Pages in a PDF                  | `PdfReader`                                                                                         | [`pdf/PdfReader.kt`](core/src/main/kotlin/keiyoushi/pdf/PdfReader.kt)                                 |
| Public Firestore database       | `Firestore`, `structuredQuery`, `fieldsAs`                                                          | [`firestore/`](core/src/main/kotlin/keiyoushi/firestore)                                              |

- Make every request with the `client` helpers and the `Fetch` matching the site's own request (see
  [Browser headers](docs/keisource.md#browser-headers)).
- Use the shared `jsonInstance` and `protoInstance`; declare another `Json` or `ProtoBuf` only for a configuration they
  lack.
- Use `runWebView` rather than creating a `WebView`, and `extractNextJs` rather than scraping a Next.js page's HTML.
- New sources keep an id or slug in `url` and the rest in `memo` (see [Stored URLs and `memo`](#stored-urls-and-memo));
  take links with `element.absUrl("href")`, not `baseUrl` plus a path.
- Add `GraphQLErrorInterceptor` in `configureClient` to show the GraphQL message of a non-2xx error reply; the source
  gets an `IOException`, not a `GraphQLException`. A 2xx reply with `errors` still needs `parseGraphQLAs`.
- JSON models: see [DTOs](#dtos).

### Extension main class

The class annotated with `@Source` and referenced by your `source {}` block(s). **All
extensions must implement `KeiSource`**, either directly or through a theme.
A `@Source` class that extends `HttpSource` directly fails the build.

> [!NOTE]
> `className` is set to `keiyoushi.source.Generated` automatically by the build system.

| Class              | Description                                                                                                                                                                                     |
|--------------------|-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `SourceFactory`    | **Obsolete.** Used to expose multiple `Source`s manually. With `source {}` blocks, this is generated automatically.                                                                             |
| `KeiSource`        | **The base class for all online sources**. A suspend-based API. Use this directly or extend a `KeiSource`-based theme base class. See [KeiSource](docs/keisource.md).                           |
| `HttpSource`       | Superclass of `KeiSource`. Do not extend it directly; `@Source` classes that do fail the build.                                                                                                 |

#### Main class key variables

> [!IMPORTANT]
> Since `source {}` blocks are required, these fields are generated and injected automatically by KSP.
> `id` and `lang` are strictly owned by the DSL/codegen; overriding or declaring either in a `KeiSource` class throws fatal KSP compiler errors.
> `id`, `lang`, and `versionId` must be configured in the `source { ... }` block in `build.gradle.kts`.
> You can access `name`, `baseUrl`, `lang`, and `id` within your class (as they are part of the `HttpSource` contract), but **you must not declare or override them manually**.

| Field       | Description                                                                                                                                                     |
|-------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `name`      | Name displayed in the "Sources" tab in the app. Configured in `source { name = ... }`.                                                                         |
| `baseUrl`   | Base URL of the source without any trailing slashes. Configured in `source { baseUrl = ... }`.                                                                |
| `lang`      | An ISO 639-1 compliant language code. Configured in `source { lang = ... }`. Strictly owned by DSL; do not declare or override.                                |
| `id`        | Identifier of your source. Owned by the `source {}` DSL - derived via a hash of `name + lang + versionId` unless set explicitly there. Only set it explicitly in the `source {}` block (never in the source class) when renaming a source or preserving an existing autogenerated ID - see [Renaming existing sources](docs/extension-module.md#renaming-existing-sources). |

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

- **Cloudflare:** don't handle challenges in the source by any means (status code, headers, page title); the app
  solves them before the response reaches the source.
- **Selectors over regex:** parse HTML with structural selectors, not complex regexes.
- **Use `ownText()` to avoid mutation:** To get text from an element without including text from its children, use `.ownText()`. This avoids the need to select and remove child elements (`.select().remove()`) or mutate the document.
- **Parse status using `.lowercase()`:** When comparing strings for status parsing (e.g., `contains("ongoing")`), prefer calling `.lowercase()` on the source string once instead of using `ignoreCase = true` on multiple `contains` checks.

### Extension call flow

This section walks through the app-level behavior (pagination, caching, mandatory fields, etc.)
behind each `KeiSource` method - see [KeiSource](docs/keisource.md#keisource) for the method signatures themselves.

#### Popular Manga

a.k.a. the Browse source entry point in the app (invoked by tapping on the source name).

- The app calls `getPopularMangaList` which should return a `MangasPage` containing the first batch of
  found `SManga` entries.
  - This method supports pagination. When user scrolls the manga list and more results must be fetched,
      the app calls it again with increasing `page` values (starting with `page=1`) while `MangasPage.hasNextPage`
      is `true`. Set it to `false` on the last page: an empty page shows a "No results found" error.
- To show the list properly, the app needs `url`, `title` and `thumbnailUrl`. You **must** set them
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
  - If the query itself is a URL, `getMangaByUrl` is called instead - see [KeiSource](docs/keisource.md#keisource).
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

- When a user taps on a manga, `getMangaUpdate` is called (with `fetchDetails`/`fetchChapters` set
  according to what's needed) and the results are cached.
  - A `SManga` entry is identified by its `url`.
- `fetchDetails = true` asks for updated manga details.
  - `SManga.initialized` tells the app whether details need fetching. You do not need to set it
      yourself: `KeiSource` always sets it to `true` on the returned manga.
  - `SManga.genres` is a list with one entry per genre or tag (`elements.map { it.text() }`, no `joinToString`).
  - `SManga.description` is Markdown: build it with `MarkdownDescription.Builder` or `toMarkdown`, and pass plain text
    through `escapeMarkdown`.
  - `SManga.status` is an `SManga.Status` value, `SManga.Status.UNKNOWN` by default. A manga the site (often a
    scanlator) stopped releasing is `DROPPED`, one whose publication ended early is `CANCELLED`, and one not started
    yet is `UPCOMING` ([older apps](#apps-without-tachiyomix-17)).
  - Set `SManga.altTitles` to the other titles the source lists for the manga, not in the description ([older apps](#apps-without-tachiyomix-17)).
  - If the source rates the manga, set `SManga.rating` with `SManga.Rating.of(value, max, votes)`, `max` being the top
    of the site's scale. Leave it `null` for an unrated manga, not `0` ([older apps](#apps-without-tachiyomix-17)).
  - If the source counts views, likes or followers (subscribers, bookmarks) of the manga, set `SManga.stats`
    (`SManga.Stats(views = 1200)`), leaving out counts it doesn't give ([older apps](#apps-without-tachiyomix-17)).
  - Set `SManga.externalLinks` to the source's links to other sites about the manga (official site, stores, raw
    source) as `SManga.ExternalLink(label, url)` ([older apps](#apps-without-tachiyomix-17)).
  - Labelled facts with no member of their own (publisher, year, characters, parodies) go in `SManga.extraInfo` as
    `SManga.ExtraInfo(label, value)` or `SManga.ExtraInfo(label, values)`, the label in the source's language ([older apps](#apps-without-tachiyomix-17)).
  - In a source with `lang = "all"`, set `SManga.language` to the manga's language as an IETF BCP 47 tag (`en`,
    `pt-BR`); other sources leave it `null`. Set `SManga.originalLanguage` when the source says what language the
    manga first came out in; a type of Manga, Manhwa or Manhua gives `ja`, `ko` or `zh`, which
    `comicTypeLanguage(type)` maps for you, and `countryLanguage(code)` does the same for a country (`KR`)
    ([older apps](#apps-without-tachiyomix-17)).
  - If the source gives an age rating, set `SManga.contentRating` (`Everyone`, `Teen`, `Mature` or `Adults`) and keep
    any rating genre tags ([older apps](#apps-without-tachiyomix-17)).
  - If the source links the manga to trackers, set `SManga.trackers` to each tracker's id for it
    (`SManga.Trackers(myAnimeList = "21")`), the id as the tracker's API uses it, or `links.toTrackers()` when the
    source gives links ([older apps](#apps-without-tachiyomix-17)).
  - If the source has a wide header image, set `SManga.banner` to its URL ([older apps](#apps-without-tachiyomix-17)).
  - If the source states how its entries read, set `SManga.readingMode` (`RightToLeft`, `LeftToRight` or
    `LongStrip`). Leave it `null` when the source doesn't say ([older apps](#apps-without-tachiyomix-17)).
  - Backups store nearly all known manga fields (author, genres, description, thumbnail, chapters,
      etc.), not just `url`/`title` - restoring a backup writes that stored data straight into the
      local library without a fresh network fetch. Fill in every field you can during
      `getMangaUpdate` (details), since there's no guarantee of another automatic re-fetch beyond
      a manual Swipe-to-Refresh.
  - If a `SManga` is cached, details are only re-fetched when the user performs a manual update
      (Swipe-to-Refresh).
- `fetchChapters = true` asks for the chapter list.
  - **The list should be sorted descending by the source order**.
- `getMangaUrl` backs "Open in WebView"; see [KeiSource](docs/keisource.md#keisource) for when to override it.

#### Chapter

- Keep the site's chapter names as they are. Set `SChapter.number` only from a number the site gives, not from a
  position in the list; left at its `Double.NaN` default, the app reads the number off the name. Set it to `null`
  only for a chapter the site leaves unnumbered, which stops the app looking. Set `SChapter.volume` when the site
  groups chapters into volumes; it stays `null` when the site doesn't say ([older apps](#apps-without-tachiyomix-17)).

- In a source with `lang = "all"`, set `SChapter.language` to the chapter's language as an IETF BCP 47 tag; other
  sources leave it `null` ([older apps](#apps-without-tachiyomix-17)).

- Set `SChapter.note` to a short piece of text the site shows next to the chapter, such as when a locked chapter
  unlocks. Set `SChapter.stats` to the chapter's view and like counts ([older apps](#apps-without-tachiyomix-17)).

- `SChapter.dateUpload` is the [UNIX Epoch time](https://en.wikipedia.org/wiki/Unix_time)
  **expressed in milliseconds**.
  - If you do not pass `SChapter.dateUpload` and leave it at zero, the app will use the default date
      instead, but it is recommended to fill it if available.
  - Use the `keiyoushi.utils` date helpers described in
      [core utilities](#keiyoushiutils-core-utilities) to convert the source's
      date format into epoch milliseconds - they already return `0L` on failure, so no extra
      `runCatching`/fallback handling is needed on your end.
  - If parsing fails, return `0L` so the app uses the default date
      instead.
  - The app will overwrite the dates of existing chapters **UNLESS** `0L` is returned.
  - If the source only provides the manga's update date, assign it to the latest chapter only.

- `SChapter.scanlators` lists the chapter's groups, one entry each (`listOfNotNull(group)` for one).

- If the source has a thumbnail image per chapter, set `SChapter.thumbnail` to
  `SChapter.Thumbnail(url, aspectRatio)`, where `aspectRatio` is the image's width divided by its height
  (defaults to `1.0`) ([older apps](#apps-without-tachiyomix-17)).

- If a chapter needs unlocking before it can be read (payment, waiting, login), set `SChapter.contentAccess` to
  `Locked`, or `Scheduled(unlockAt)` when it unlocks on its own at a known time; `Unlocked` for one the user has
  unlocked. Don't add 🔒 to the name: [older apps](#apps-without-tachiyomix-17) show `🔒 ` before the chapter name
  instead.

- `getChapterUrl` backs "Open in WebView" in the reader; override it like `getMangaUrl`.

#### Chapter Pages

- When a user opens a chapter, `getPageList(chapter)` is called and should return the full list of
  `Page`s directly - fetch and parse the page data in this same suspend function.
- If a page's `imageUrl` isn't known upfront, leave `Page.imageUrl` empty; while the chapter is open
  in the reader or being downloaded, `getImageUrl(page)` is then called lazily to resolve it. This is
  a plain `suspend fun String` - make your request with `client` (see
  [core utilities](#keiyoushiutils-core-utilities)) and return the URL directly; there's no
  separate request/parse split to override, and you don't need to override `getImageUrl` at all if
  every `Page.imageUrl` is already filled by `getPageList`.
- If the source provides all `Page.imageUrl` values directly, you can fill them and leave `Page.url`
  empty. When set, `Page.url` and `Page.imageUrl` must be absolute URLs. `Page.url` may be empty if `imageUrl` is already filled.
- The list of `Page`s should be returned already sorted; the `index` field is ignored.
- Data the image request needs goes in a URL fragment on `Page.imageUrl` or `Page.url`; see
  [Stored URLs and `memo`](#stored-urls-and-memo).
- If the site plays background music, set `SChapter.hasMusic` and `Page.musicKey` on every page a track plays on (same
  key on consecutive pages = one track). Use a stable key, such as the track's id, and override `getMusicRequest` when
  it isn't a URL ([older apps](#apps-without-tachiyomix-17)).

#### Apps without tachiyomix 1.7

Set these regardless of the app. Apps built on an older tachiyomix handle them as follows.

| Field or feature                                          | Apps without tachiyomix 1.7                                         |
|-----------------------------------------------------------|---------------------------------------------------------------------|
| `SMangaUpdate` callbacks                                  | `KeiSource` runs both concurrently.                                 |
| `SManga.contentRating`                                    | Ignored; they show the rating genre tags.                      |
| `SManga.trackers`                                         | Ignored.                                                            |
| `SManga.banner`                                           | Not shown.                                                          |
| `SManga.readingMode`                                      | Ignored.                                                            |
| `SManga.Status.DROPPED`, `UPCOMING`                       | Sent as `CANCELLED` and `UNKNOWN`.                                  |
| `SManga.altTitles`, `externalLinks`                       | In the description, under English headings.                         |
| `SManga.rating`, `stats`, `extraInfo`                     | In the description.                                                 |
| `SManga.language`, `originalLanguage`                     | Ignored; keep any language or type genre tags.                      |
| `SChapter.number`                                         | Sent as the old `chapter_number`; `NaN` as `-1`, `null` as `-2`.    |
| `SChapter.volume`, `language`, `note`, `stats`            | Ignored; the chapter name is left as the source wrote it.           |
| `SChapter.thumbnail`                                      | Not shown.                                                          |
| `SChapter.hasMusic`, `Page.musicKey`                      | No music; ` ♫` is appended to the chapter name.                     |
| `supportsRelatedMangas`, `getRelatedMangaList`            | Not called, except on Komikku.                                      |

### Misc notes

Style rules are covered by the `Kei*` lint checks in `lint-rules/`, mostly as warnings that don't fail the build; a
warning's message is its reference.
The notes below go beyond what lint checks.

- **Host checks:** derive the site's own host from `baseUrl` in every check against it (`==`, `endsWith`,
  `contains`, `when`), so mirrors and custom URLs keep working.
- <a id="stored-urls-and-memo"></a>**Stored URLs and `memo`:** store just the id or slug in `SManga.url` and
  `SChapter.url`, and any other data the source needs later in their `memo: JsonObject`, not in a URL fragment.
  Fragments belong only on a page's URLs, for data the image request needs: on `Page.imageUrl` when an interceptor
  reads it, on `Page.url` when `getImageUrl` or `getImageRequest` does. OkHttp doesn't send them, so nothing needs
  stripping. In an existing source, keep the `url` form already stored, trailing slash included, and put new data in
  `memo`: a changed chapter `url` brings every stored chapter back as new.

  ```kotlin
  import keiyoushi.utils.stringOrNull
  import kotlinx.serialization.json.buildJsonObject
  import kotlinx.serialization.json.put

  // In a listing or getMangaUpdate:
  val manga = SManga(
      url = slug,
      title = titleText,
      memo = buildJsonObject {
          put("internal_id", id)
      },
  )

  // In getMangaUpdate:
  val internalId = manga.memo["internal_id"]?.stringOrNull
  ```
- **Don't cache large data in memory:** a source instance lives as long as the app, so a class- or top-level
  `var`/`val` holding unbounded data (a fetched manga list, parsed DTOs, a chapter's page list) is never collected.
  Re-fetch or re-derive it; cache only small values such as an auth token, narrowly scoped.
- **Separate custom headers:** build headers for a specific endpoint (AJAX, API) in a variable or class-level
  property, not inline in a `client.get`/`client.post` call.
- **Code organization:** group related methods, in the order Popular → Latest → Search → Details → Chapters → Pages →
  Filters → Utilities, without section header comments.
- <a id="dtos"></a>**DTOs:** parse into `@Serializable` classes with `parseAs<T>()` and send `@Serializable` request
  classes with `toJsonRequestBody()`, not request bodies built with `buildJsonObject`. Map only the fields you use,
  make fields used only inside the DTO `private`, and give mandatory fields (id, title) no default and no nullable
  type, so broken entries fail to parse.
- **DTO extensions:** mapping extensions such as `fun MyDto.toSManga()` live in the DTO file, not the source class.

### Advanced Extension features

#### Extension logic and app features

- **Mandatory fields:** `SManga.title`/`url` and `SChapter.name`/`url`. A fixed chapter `name` such as `"Chapter"` is fine for sources with a single chapter per entry
  (galleries); otherwise never substitute any placeholder for a missing mandatory field.
- **Optional fields:** use safe calls (`?.`), not `!!`, so a missing thumbnail or description doesn't fail the parse;
  `mapNotNull` keeps the rest of a list when one item fails.
- **Extension `name` field:** no qualifiers in `name`; the app groups sources by language.
- **`supportsLatest` convention:** If a source only has the latest listing, use that for the popular listing and set `supportsLatest = false`.
- **When to bump `source { versionId = ... }`:** The `versionId` field in the `source {}` block dictates how the source's ID is auto-computed. **Only bump it if the source's URL structure fundamentally changes** (e.g., old manga URLs no longer work and there is no way to create a redirect). Bumping this forces all users to re-migrate their bookmarks.
- **Self-hosted sources:** If you are adding a source for a self-hosted server (e.g., StashApp, Komga, Suwayomi), implement the `UnmeteredSource` interface in your class. This tells the app not to apply standard rate-limiting to the user's local server.
- **Update Strategy:** For gallery sources or sources where entries are completed upon upload, set `SManga.updateStrategy = UpdateStrategy.ONLY_FETCH_ONCE` so library updates skip them. The default is `ALWAYS_UPDATE`.
- **Preserving Source ID:** If you change a source's `name` or `lang`, its auto-generated `id` changes, disconnecting existing users' libraries. To prevent this, set `id` explicitly to the old value (found in `index.json`) in the `source {}` block in `build.gradle.kts`. Do NOT override `id` in your source class, as doing so throws a fatal KSP compiler error. See [Renaming existing sources](docs/extension-module.md#renaming-existing-sources).
- **Empty lists:** when the site lists no chapters or a chapter has no pages (locked, empty), return an empty list
  from `getMangaUpdate` or `getPageList` rather than throwing; the app shows a localized error.
- **Fallbacks:** parse what the site sends. Don't add a fallback selector, field or request, or a blank check, for a
  case you haven't seen on it.
- **Login:** users log in through WebView, whose cookies `client` shares; when a request needs a session, the error
  tells them so. If the source must log in itself, do it in the request that needs it or in an interceptor, not from a
  preference listener.
- **Comments:** short and in English; no comments restating obvious code.

#### Configurable Sources and Preferences

Always try to avoid adding preferences. Pick the behavior that works best and hardcode it. In particular:

- **An option that is better for everyone:** make it the behavior. If one image host serves higher quality or
  unwatermarked images, use that host instead of adding a setting to pick it.
- **Base URL and mirrors:** use `baseUrl { mirrors(...) }` or `baseUrl { custom(...) }` in `build.gradle.kts`, which
  generate the preference. Don't write your own.
- **Rate limits, retries and fetch methods:** hardcode a value that works, and keep one way of fetching the data.
- **Narrowing a search:** use a [filter](#filters).
- **Filtering the chapter list:** set `scanlator`; users can filter by it in the app.

Don't filter a listing on the client: a page left with no entries ends the list, even when the site has more pages.

If a preference really can't be avoided:

- Implement `ConfigurableSource` and read the values through `getPreferences()` or `getPreferencesLazy()`.
- Read a value where it is used or in a `get()` property, not in a `val` or `by lazy`, so a change applies without
  restarting the app.
- When you rename a key or change what its value means, migrate the old value in the `getPreferencesLazy { }` block.
- Don't save the value in `setOnPreferenceChangeListener`; Android does that when the listener returns `true`.

## Submitting the changes

Open a Pull Request from a branch of your fork, not from `main`
([fork and pull request workflow](https://gist.github.com/Chaser324/ce0505fbed06b947d962)). For Git in Android
Studio, see the "How to Contribute to an Existing Git Repository in Android Studio" section of
[this guide](https://learntodroid.com/how-to-use-git-and-github-in-android-studio/).

Build your changes in Android Studio and test them in the app before submitting; untested PRs are not merged.

### Pull Request checklist

The PR body starts with the checklist from [the PR template](.github/pull_request_template.md). Tick every item
that applies. A PR is moved to draft if the testing box isn't ticked, or if it's AI-assisted and the review box
isn't ticked. Tick them once they're true, then mark the PR ready for review.
