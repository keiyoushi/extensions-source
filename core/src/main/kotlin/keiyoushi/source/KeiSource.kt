package keiyoushi.source

import android.util.Log
import com.squareup.zstd.okio.zstdCompress
import com.squareup.zstd.okio.zstdDecompress
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.online.HttpSource
import keiyoushi.network.BaseUrlFetchInterceptor
import keiyoushi.network.BrowserCallInterceptor
import keiyoushi.network.BrowserHeadersInterceptor
import keiyoushi.network.CacheControlInterceptor
import keiyoushi.network.Deflate
import keiyoushi.network.Fetch
import keiyoushi.network.RateLimitInterceptor
import keiyoushi.network.fetch
import keiyoushi.network.kind
import keiyoushi.source.model.AppSupport
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.newSMangaUpdate
import keiyoushi.source.model.toCore
import keiyoushi.source.model.toLib
import keiyoushi.utils.applicationContext
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.jsonInstance
import keiyoushi.utils.keepDetailsOf
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.okio.decodeFromBufferedSource
import kotlinx.serialization.json.okio.encodeToBufferedSink
import okhttp3.CompressionInterceptor
import okhttp3.Dispatcher
import okhttp3.Gzip
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.brotli.Brotli
import okhttp3.brotli.BrotliInterceptor
import okhttp3.zstd.Zstd
import okio.buffer
import okio.sink
import okio.source
import java.io.File
import java.io.IOException
import java.net.URI
import java.net.URISyntaxException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.seconds
import eu.kanade.tachiyomi.source.model.MangasPage as LibMangasPage
import eu.kanade.tachiyomi.source.model.Page as LibPage
import eu.kanade.tachiyomi.source.model.SChapter as LibSChapter
import eu.kanade.tachiyomi.source.model.SManga as LibSManga
import eu.kanade.tachiyomi.source.model.SMangaUpdate as LibSMangaUpdate
import tachiyomix.source.Migration as LibMigration

private val BASE_URL_FETCH_TIMEOUT = 10.seconds

abstract class KeiSource : HttpSource() {

    // make `headers` not lazy
    init {
        val delegate = object : Lazy<Headers> {
            override val value: Headers get() = headersBuilder().build()
            override fun isInitialized(): Boolean = true
        }

        HttpSource::class.java.getDeclaredField($$"headers$delegate").apply {
            isAccessible = true
            set(this@KeiSource, delegate)
        }
    }

    /**
     * Customizes the OkHttpClient builder. Subclasses can override this to configure timeouts,
     * add application/network interceptors, or configure cookie/cache/dns settings.
     */
    protected open fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = this

    final override val client: OkHttpClient by lazy {
        network.client.newBuilder().apply {
            with(interceptors()) {
                check(
                    this.any { it.javaClass.simpleName == "UncaughtExceptionInterceptor" },
                ) {
                    "UncaughtExceptionInterceptor must be present in default client"
                }

                check(
                    this.any { it.javaClass.simpleName == "UserAgentInterceptor" },
                ) {
                    "UserAgentInterceptor must be present in default client"
                }

                check(
                    this.any { it.javaClass.simpleName == "CloudflareInterceptor" },
                ) {
                    "CloudflareInterceptor must be present in default client"
                }
            }

            with(networkInterceptors()) {
                check(
                    this.none { it.javaClass.simpleName == "IgnoreGzipInterceptor" },
                ) {
                    "IgnoreGzipInterceptor must not be present in default client"
                }

                check(
                    this.none { it is BrotliInterceptor },
                ) {
                    "BrotliInterceptor must not be present in default client"
                }
            }

            // first, so source interceptors only see the fetched url
            fetchableBaseUrl?.let { preferences ->
                addInterceptor(BaseUrlFetchInterceptor({ baseUrl }) { fetchBaseUrlsBlocking(preferences) })
            }

            configureClient()

            // cf interceptor below source specific interceptors
            interceptors().apply {
                // some sources remove the cf interceptor, so do nullable check
                val cloudflareInterceptor = firstOrNull { it.javaClass.simpleName == "CloudflareInterceptor" }
                if (cloudflareInterceptor != null) {
                    remove(cloudflareInterceptor)
                    add(cloudflareInterceptor)
                }
            }

            // the browser headers for requests with a Fetch
            addInterceptor(BrowserCallInterceptor({ baseUrl }, { imageFetch }))
            // last application interceptor; the encodings and order browsers send
            addInterceptor(CompressionInterceptor(Gzip, Deflate, Brotli, Zstd))

            // allow caching when server doesn't explicitly say anything
            addNetworkInterceptor(CacheControlInterceptor())

            addNetworkInterceptor(BrowserHeadersInterceptor)

            // keep the source's rate limiter as the last network interceptor
            networkInterceptors().apply {
                val rateLimiter = firstInstanceOrNull<RateLimitInterceptor>()
                if (rateLimiter != null) {
                    remove(rateLimiter)
                    add(rateLimiter)
                }
            }
        }.build()
    }

    /**
     * Base url preferences of a source overriding [fetchBaseUrls].
     * Do not override by hand.
     */
    protected open val fetchableBaseUrl: FetchableBaseUrl? get() = null

    /**
     * Fetches the site's current base urls, in the site's order: one url, or every mirror it lists.
     *
     * Needs a `mirrors(...)` or `custom(...)` baseUrl. Runs once per source per app launch, before its first request:
     * the urls replace the mirror list, or the first one becomes the custom url and its default.
     *
     * @param client the client to use for the lookup: requests on [KeiSource.client] wait for it to finish.
     */
    protected open suspend fun fetchBaseUrls(client: OkHttpClient): List<String> = emptyList()

    private fun fetchBaseUrlsBlocking(preferences: FetchableBaseUrl) {
        // Without the interceptor that waits for this lookup, and with its own request slots
        val lookupClient = client.newBuilder()
            .dispatcher(Dispatcher())
            .callTimeout(BASE_URL_FETCH_TIMEOUT)
            .apply { interceptors().removeAll { it is BaseUrlFetchInterceptor } }
            .build()
        try {
            val urls = runBlocking { withTimeout(BASE_URL_FETCH_TIMEOUT) { fetchBaseUrls(lookupClient) } }
                .mapNotNull { it.toHttpUrlOrNull()?.resolve("/")?.toString()?.removeSuffix("/") }
                .distinct()
            if (urls.isNotEmpty()) preferences.update(urls)
        } catch (e: Exception) {
            Log.e(name, "Failed to fetch base urls", e)
        }
    }

    /**
     * Customizes the base Headers builder. Subclasses can override this to append source-specific
     * headers.
     *
     * Note: `User-Agent` and `Referer` are set here. The other browser headers, `Origin` included, are added per
     * request kind; headers set here or on a request are kept.
     */
    protected open fun Headers.Builder.configureHeaders(): Headers.Builder = this

    final override fun headersBuilder() = super.headersBuilder()
        .set("Referer", "$baseUrl/")
        .configureHeaders()

    /**
     * Fetches a page of popular manga from the source.
     *
     * @param page The page number to retrieve.
     * @return A [MangasPage] containing the list of manga and whether there is a next page.
     */
    abstract suspend fun getPopularMangaList(page: Int): MangasPage

    final override suspend fun getPopularManga(page: Int): LibMangasPage = getPopularMangaList(page).toLib()

    /**
     * Whether the source supports fetching a list of latest manga updates.
     */
    override val supportsLatest get() = true

    /**
     * Fetches a page of latest manga updates from the source.
     *
     * @param page The page number to retrieve.
     * @return A [MangasPage] containing the list of updated manga and whether there is a next page.
     */
    abstract suspend fun getLatestMangaList(page: Int): MangasPage

    final override suspend fun getLatestUpdates(page: Int): LibMangasPage = getLatestMangaList(page).toLib()

    /**
     * Fetches a page of manga matching the query and filters.
     *
     * @param page The page number to retrieve.
     * @param query The search query.
     * @param filters The list of filters to apply.
     * @return A [MangasPage] containing the matching manga and whether there is a next page.
     */
    abstract suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage

    /**
     * Fetches details of a single manga directly using its HTTP URL.
     * Used for resolving URL search queries in the browser or search bar.
     *
     * @param url The [HttpUrl] of the manga.
     * @return The [SManga] details if resolved successfully, or null.
     */
    protected open suspend fun getMangaByUrl(url: HttpUrl): SManga? = throw Exception("getMangaByUrl not implemented")

    /**
     * Fetches a page of manga list from given url.
     * Not needed for most sources
     *
     * @param url the [HttpUrl] of a manga list
     * @param page the page number to retrieve
     * @return a [MangasPage] containing the list of manga and whether there is a next page
     */
    protected open suspend fun getMangasByUrl(url: HttpUrl, page: Int): MangasPage {
        // A manga resolved from its url has its details, as after a details update
        val manga = getMangaByUrl(url)?.apply { initialized = true }

        return MangasPage(listOfNotNull(manga), hasNextPage = false)
    }

    final override suspend fun getSearchManga(page: Int, query: String, filters: FilterList): LibMangasPage {
        query.toHttpUrlOrNull()?.also { url ->
            return getMangasByUrl(url, page).toLib()
        }

        return getSearchMangaList(page, query, filters).toLib()
    }

    private val filterFetchInFlight = AtomicBoolean(false)
    private val filterFetchAttemptCount = AtomicInteger(0)
    private val maxFilterFetchAttempts = 3
    private val filterCacheDir: File get() =
        applicationContext.cacheDir.resolve("source_$id")
            .apply { mkdirs() }
    private val filterCacheFile: File get() =
        filterCacheDir.resolve("filters.json.zst")

    /**
     * Whether this source fetches its filters from the network
     * implement [fetchFilterData] when true
     */
    protected open val supportsFilterFetching: Boolean get() = false

    /**
     * Text shown as a filter header hint while filters are unavailable
     * Do not override by hand
     */
    protected open val filterFetchHint: String get() = "Tap 'Reset' to load filters"

    /**
     * Fetches filter data from the network.
     *
     * Only called when [supportsFilterFetching] is true, on a background coroutine.
     * Implementations should perform whatever requests are necessary and return
     * the result as a [JsonElement]
     *
     * Throwing is treated as a failed attempt and retried (see [maxFilterFetchAttempts]);
     */
    protected open suspend fun fetchFilterData(): JsonElement = JsonNull

    /**
     * Builds a [FilterList] from previously cached/fetched filter data.
     *
     * This is called synchronously every time [getFilterList] is invoked, so it must be
     * fast and must NOT perform I/O or network requests — only convert [data] into filters.
     *
     * @param data The cached filter data or null when no data is available yet
     * (e.g. first launch or fetching failed or cache deleted).
     */
    protected open fun getFilterList(data: JsonElement?): FilterList = FilterList()

    final override fun getFilterList(): FilterList {
        if (!supportsFilterFetching) return getFilterList(data = null)

        val (cached, isFresh) = readFilterCacheState()
        val parsed = cached?.let {
            try {
                getFilterList(it)
            } catch (e: Exception) {
                Log.e(name, "Failed to parse filter data", e)
                null
            }
        }

        if (parsed == null || !isFresh) {
            triggerBackgroundFilterFetch()
        }

        if (parsed != null) return parsed

        return FilterList(
            buildList {
                addAll(getFilterList(data = null))
                if (isNotEmpty()) {
                    add(Filter.Separator())
                }
                add(Filter.Header(filterFetchHint))
            },
        )
    }

    private data class FilterCacheState(val data: JsonElement?, val isFresh: Boolean)

    private fun readFilterCacheState(): FilterCacheState {
        val file = filterCacheFile
        if (!file.exists()) return FilterCacheState(data = null, isFresh = false)

        val age = System.currentTimeMillis() - file.lastModified()
        val isFresh = age <= 3.days.inWholeMilliseconds

        val data = try {
            file.source().zstdDecompress().buffer().use { source ->
                jsonInstance.decodeFromBufferedSource(JsonElement.serializer(), source)
            }
        } catch (_: Exception) {
            null
        }

        return FilterCacheState(data, isFresh)
    }

    private fun writeFilterCache(data: JsonElement) {
        val tmpFile = File.createTempFile("filters", ".tmp", filterCacheDir)

        try {
            tmpFile.sink().zstdCompress().buffer().use { sink ->
                jsonInstance.encodeToBufferedSink(JsonElement.serializer(), data, sink)
            }

            if (!tmpFile.renameTo(filterCacheFile)) {
                filterCacheFile.delete()
                if (!tmpFile.renameTo(filterCacheFile)) {
                    throw IOException("Failed to move $tmpFile to $filterCacheFile")
                }
            }
        } finally {
            tmpFile.delete()
        }
    }

    @OptIn(DelicateCoroutinesApi::class)
    private fun triggerBackgroundFilterFetch() {
        if (filterFetchAttemptCount.get() >= maxFilterFetchAttempts) return
        if (!filterFetchInFlight.compareAndSet(false, true)) return

        GlobalScope.launch(Dispatchers.IO) {
            try {
                val data = fetchFilterData()
                writeFilterCache(data)
                filterFetchAttemptCount.set(0)
            } catch (e: Exception) {
                Log.e(name, "Failed to fetch filter data", e)
                filterFetchAttemptCount.incrementAndGet()
            } finally {
                filterFetchInFlight.set(false)
            }
        }
    }

    /**
     * Fetches updated information for a manga.
     *
     * Depending on the provided flags or source availability, this may include
     * updated manga metadata, available chapters, or both.
     *
     * If a value is not requested, the existing provided value can be returned as-is.
     * The host app may apply any returned updates regardless of the flags,
     * so it’s best to avoid returning unintended or inaccurate data.
     *
     * @param manga The manga to fetch updates for.
     * @param chapters Existing chapters of the manga
     * @param fetchDetails Whether to include updated manga details.
     * @param fetchChapters Whether to include available chapters.
     */
    abstract suspend fun fetchMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate

    private val updatesInFlight = ConcurrentHashMap<String, Boolean>()

    final override suspend fun getMangaUpdate(
        manga: LibSManga,
        chapters: List<LibSChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): LibSMangaUpdate {
        check(fetchDetails || fetchChapters) { "getMangaUpdate called with nothing to fetch (fetchDetails=false, fetchChapters=false)" }

        val key = manga.url
        check(updatesInFlight.putIfAbsent(key, true) == null) { "getMangaUpdate must not be called concurrently for same manga" }

        try {
            val stored = manga.toCore()
            val update = fetchMangaUpdate(stored, chapters.map { it.toCore() }, fetchDetails, fetchChapters)

            return coroutineScope {
                val details = async { update.manga() }
                val chapterList = async { update.chapters() }
                // Related manga cost requests: fetched only for an app that takes them
                val related = update.related?.takeIf { AppSupport.mangaUpdateWithRelated }?.let { async { it() } }

                newSMangaUpdate(
                    manga = details.await().apply {
                        initialized = true
                        // Keep the stored details describe sets when a chapters-only refresh returns none
                        if (!fetchDetails) keepDetailsOf(stored)
                    }.toLib(),
                    chapters = chapterList.await().map { it.toLib() },
                    related = related?.await()?.map { it.toLib() },
                )
            }
        } finally {
            updatesInFlight.remove(key)
        }
    }

    /**
     * Whether the source supports retrieving related manga.
     *
     * Only works on Komikku
     */
    override val supportsRelatedMangas get() = false

    /**
     * Whether to fall back to searching the source by the manga's title if a direct related manga list is unavailable.
     *
     * Only works on Komikku
     */
    protected open val supportRelatedMangasBySearch get() = false

    @Deprecated("Hidden", level = DeprecationLevel.HIDDEN)
    final override val disableRelatedMangasBySearch get() = !supportRelatedMangasBySearch

    @Deprecated("Hidden", level = DeprecationLevel.HIDDEN)
    final override val disableRelatedMangas get() = false

    /**
     * Fetches a list of related manga for the specified manga.
     *
     * Only works on Komikku
     *
     * @param manga The reference manga.
     * @return A list of related [SManga].
     */
    open suspend fun fetchRelatedMangaList(manga: SManga): List<SManga> = emptyList()

    final override suspend fun fetchRelatedMangaList(manga: LibSManga): List<LibSManga> = fetchRelatedMangaList(manga.toCore()).map { it.toLib() }

    /**
     * Returns the absolute web URL for the provided manga.
     * Used for the WebView ("Open in WebView") and sharing features.
     *
     * @param manga The manga.
     * @return The absolute URL of the manga.
     */
    open fun getMangaUrl(manga: SManga): String = baseUrl + manga.url

    final override fun getMangaUrl(manga: LibSManga): String = getMangaUrl(manga.toCore())

    /**
     * Returns the absolute web URL for the provided chapter.
     * Used for the WebView ("Open in WebView") and sharing features.
     *
     * @param chapter The chapter.
     * @return The absolute URL of the chapter.
     */
    open fun getChapterUrl(chapter: SChapter): String = baseUrl + chapter.url

    final override fun getChapterUrl(chapter: LibSChapter): String = getChapterUrl(chapter.toCore())

    /**
     * Get the list of pages a chapter has. Pages should be returned
     * in the expected order; the index is ignored.
     *
     * @param chapter the chapter.
     * @return the pages for the chapter.
     */
    abstract suspend fun getPageList(chapter: SChapter): List<Page>

    final override suspend fun getPageList(chapter: LibSChapter): List<LibPage> = getPageList(chapter.toCore()).map { it.toLib() }

    /**
     * Returns the whole chapter as one download (an archive), for apps that ask for it (a preview API member: an app
     * without it never calls this).
     *
     * @throws UnsupportedOperationException if the source doesn't support full chapter downloads.
     */
    open suspend fun getFullChapter(chapter: SChapter): Response = throw UnsupportedOperationException("Full chapter downloads are not supported")

    final override suspend fun getFullChapter(chapter: LibSChapter): Response = getFullChapter(chapter.toCore())

    /**
     * Migrations of the source's stored manga, for apps that run them (a preview API member: an app without it never
     * calls this).
     */
    open fun getMigrationList(): List<Migration> = emptyList()

    final override fun getMigrations(): List<LibMigration> = getMigrationList().map(::MigrationToApp)

    // Only an app that calls getMigrations, and so has tachiyomix.source.Migration, loads this
    private class MigrationToApp(private val migration: Migration) : LibMigration {
        override val version get() = migration.version

        override suspend fun migrate(mangas: List<LibSManga>) = migration.migrate(mangas.map { it.toCore() }).map { (url, manga) -> url to manga?.toLib() }
    }

    /**
     * Returns the image url for [page]. Only called when [Page.imageUrl] is null.
     *
     * @param page the page whose image url has to be fetched.
     */
    open suspend fun getImageUrl(page: Page): String = throw UnsupportedOperationException("getImageUrl not implemented")

    final override suspend fun getImageUrl(page: LibPage): String = getImageUrl(page.toCore())

    /**
     * How page images and the covers the app loads go out: [Fetch.IMAGE] sends the headers a browser sends for them;
     * [Fetch.NONE] sends them as built.
     */
    protected open val imageFetch: Fetch get() = Fetch.IMAGE

    /**
     * Builds the request for a page's image. A GET without a [Fetch] is sent with [imageFetch].
     *
     * @param page the page.
     * @return the request for its image.
     */
    protected open fun getImageRequest(page: Page): Request = Request.Builder()
        .url(page.imageUrl!!)
        .headers(headers)
        .build()

    /** The request the app makes for [page]'s image, for a source that needs it itself. */
    fun imageRequest(page: Page): Request = imageRequest(page.toLib())

    final override fun imageRequest(page: LibPage): Request {
        val request = getImageRequest(page.toCore())
        val image = request.kind == null && request.method == "GET"
        return if (image) request.newBuilder().fetch(imageFetch).build() else request
    }

    /** Sets [SChapter.url] to [url] without its scheme and domain, so it survives a domain change. */
    fun SChapter.setUrlWithoutDomain(url: String) {
        this.url = urlWithoutDomain(url)
    }

    /** Sets [SManga.url] to [url] without its scheme and domain, so it survives a domain change. */
    fun SManga.setUrlWithoutDomain(url: String) {
        this.url = urlWithoutDomain(url)
    }

    private fun urlWithoutDomain(orig: String): String = try {
        val uri = URI(orig.replace(" ", "%20"))
        buildString {
            append(uri.path)
            uri.query?.let { append('?').append(it) }
            uri.fragment?.let { append('#').append(it) }
        }
    } catch (_: URISyntaxException) {
        orig
    }
}
