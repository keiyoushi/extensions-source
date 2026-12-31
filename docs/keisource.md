# KeiSource

`KeiSource` (package `keiyoushi.source`) is a suspend-function-based source API. Use it for every
new source.

Methods you must implement (no default - the class will not compile without them):

| Method                                                                                                                               | Notes                                                                                                                                      |
|--------------------------------------------------------------------------------------------------------------------------------------|--------------------------------------------------------------------------------------------------------------------------------------------|
| `suspend fun getPopularMangaList(page: Int): MangasPage`                                                                             | Make your HTTP calls with `client` (see [core utilities](../CONTRIBUTING.md#keiyoushiutils-core-utilities)) directly inside this function. |
| `suspend fun getLatestMangaList(page: Int): MangasPage`                                                                              | Only called when `supportsLatest` is `true` (defaults to `true` on `KeiSource`).                                                           |
| `suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage`                                          | Plain-text/filter search only; URL search queries are already routed to `getMangaByUrl`/`getMangasByUrl` instead.                          |
| `suspend fun getMangaUpdate(manga: SManga, chapters: List<SChapter>, fetchDetails: Boolean, fetchChapters: Boolean): SMangaUpdate`   | See below - whether to honor the flags depends on whether details and chapters come from the same request.                                 |
| `suspend fun getPageList(chapter: SChapter): List<Page>`                                                                             | Fetch and parse the page list directly here.                                                                                               |

Optional overrides (each has a working default; override only when your source needs different behavior):

| Method                                                             | Default                                                          | Override when...                                                                                                                                                                                        |
|----------------------------------------------------------------------|----------------------------------------------------------------|------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `fun getHomeUrl(): String`                                            | Returns `baseUrl`.                                              | The browse screen's "Open in WebView" action should land somewhere other than `baseUrl` (e.g. the source's real site differs from the API host used as `baseUrl`).                                      |
| `suspend fun getImageUrl(page: Page): String`                         | Not called unless a `Page.imageUrl` is empty.                   | A page's image URL can't be determined upfront in `getPageList` and must be resolved lazily once the chapter is opened - see [Chapter Pages](../CONTRIBUTING.md#chapter-pages). Make your request with `client` and return the URL directly. |
| `fun getImageRequest(page: Page): Request`                            | A GET of `page.imageUrl` with `headers`.                        | The image needs other headers or a different URL. A GET without a `Fetch` is sent with `imageFetch`. See [Browser headers](#browser-headers). |
| `suspend fun getMusicRequest(page: Page): Request`                    | A GET of `page.musicKey` with `headers`.                        | `musicKey` isn't a URL, or the music needs another request first, such as a short-lived signed URL. A GET without a `Fetch` is sent with `Fetch.MEDIA`. |
| `val imageFetch: Fetch`                                               | `Fetch.IMAGE`.                                                  | The site's page images or covers must go out as built, without browser image headers: `Fetch.NONE`.                                                                                     |
| `fun getMangaUrl(manga: SManga): String`                              | Returns `baseUrl + manga.url`.                                  | That doesn't land on the manga's page, the usual case when `url` holds an id or slug ([Stored URLs and `memo`](../CONTRIBUTING.md#stored-urls-and-memo)): build it (`"$baseUrl/manga/${manga.url}"`). |
| `fun getChapterUrl(chapter: SChapter): String`                        | Returns `baseUrl + chapter.url`.                                | Same reasoning as `getMangaUrl`, for chapters.                                                                                                                                                            |
| `suspend fun getMangaByUrl(url: HttpUrl): SManga?`                    | Throws (unimplemented).                                         | Almost always: this backs URL search (pasting/opening a manga link for this source). Return `null` if the URL isn't recognized - leaving this unimplemented means URL search crashes for this source.  |
| `suspend fun getMangasByUrl(url: HttpUrl, page: Int): MangasPage`     | Wraps `getMangaByUrl`'s result into a single-item `MangasPage`. | A URL can resolve to more than one manga (e.g. a listing/category page URL) - override this instead of/alongside `getMangaByUrl`.                                                                       |
| `val supportsRelatedMangas: Boolean`                                  | `false`.                                                         | Recommended whenever the site itself surfaces related/similar manga - set to `true` and implement `getRelatedMangaList`. Komikku and tachiyomix 1.7 apps only ([older apps](../CONTRIBUTING.md#apps-without-tachiyomix-17)).                                                  |
| `val supportRelatedMangasBySearch: Boolean`                           | `false`.                                                         | Related manga should fall back to searching the source by title when a direct related-manga list isn't available. **Only works on Komikku.**                                                           |
| `suspend fun getRelatedMangaList(manga: SManga): List<SManga>`        | Returns `emptyList()`.                                           | Only called when `supportsRelatedMangas` is `true`.                                                                                                                                                      |
| `val supportsFilterFetching: Boolean`                                 | `false`.                                                         | The source needs to fetch its filter options from the network - see filter fetching below.                                                                                                              |
| `suspend fun fetchFilterData(): JsonElement`                          | Returns `JsonNull`.                                              | Paired with `supportsFilterFetching = true`.                                                                                                                                                              |
| `fun getFilterList(data: JsonElement?): FilterList`                   | Returns an empty `FilterList`.                                   | The source has any filters at all, fetched or static.                                                                                                                                                    |
| `suspend fun fetchBaseUrls(client: OkHttpClient): List<String>`       | Returns an empty list.                                           | The site publishes its current domain and the source uses `mirrors` or `custom` - see [baseUrl modes](extension-module.md#baseurl-modes).                                                                                  |
| `fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder`    | No changes.                                                      | Timeouts, extra interceptors, cookie/cache/DNS config - `client` itself is `final` on `KeiSource`.                                                                                                       |
| `fun Headers.Builder.configureHeaders(): Headers.Builder`             | No changes.                                                      | Extra default headers beyond the `Referer` `KeiSource` already sets - `headersBuilder()` itself is `final`.                                                                                              |

**`getMangaUpdate`:** if manga details and the chapter list come from the same page or the same
API response, fetch and parse it once and return both the updated `SManga` and the full chapter
list, regardless of the `fetchDetails`/`fetchChapters` flags - there's no separate request to skip,
so honoring the flags would just mean discarding data you already parsed. If details and chapters
instead live behind separate pages/endpoints, only fetch what each flag actually asks for; when
both `fetchDetails` and `fetchChapters` are `true`, they should run concurrently. `getMangaUpdate` returns
`keiyoushi.source.model.SMangaUpdate` (the callback shape of extensions-lib 1.7). Apps with tachiyomix 1.7 call only
the `manga` and `chapters` callbacks they need ([older apps](../CONTRIBUTING.md#apps-without-tachiyomix-17)).
When both callbacks need the same data (such as an id), fetch it up front and do everything else inside the callbacks.

```kotlin
import keiyoushi.source.model.SMangaUpdate

override suspend fun getMangaUpdate(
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
  [core utilities](../CONTRIBUTING.md#keiyoushiutils-core-utilities)), with a `User-Agent` identifying Chrome, Firefox, Safari or WKWebView, gets the headers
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
  - A site that serves phones and desktops different pages gets the app's `User-Agent` changed with
    `setMobileUserAgent()` or `setDesktopUserAgent()` (`keiyoushi.network`), never a fixed one:
    `override fun Headers.Builder.configureHeaders() = setDesktopUserAgent()`.
  - A site that asks to tell the app's traffic apart gets `setAppUserAgent()`, which names the app, the extension and
    this repository. Requests then go out without the browser headers.
- **Filter fetching:** if a source needs to fetch its filter options from the network, set
  `supportsFilterFetching = true`, implement `fetchFilterData()` (returns the raw filter data as a
  `JsonElement`, called on a background coroutine, attempted up to 3 times total on failure, and
  cached to disk for 3 days), and implement `getFilterList(data: JsonElement?)` (pure, synchronous - build a
  `FilterList` from cached data, `null` on first launch or if fetching failed/hasn't completed yet).
