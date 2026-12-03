package eu.kanade.tachiyomi.extension.en.theblank

import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.source.SMangaUpdate
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.stringOrNull
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonElement
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import kotlin.time.Clock
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

@Source
abstract class TheBlank : KeiSource() {

    private val apiUrl get() = "$baseUrl/api/partner/v1"

    override val supportsLatest = false

    // User-Agent and Key issued by G. Nox Belli
    override fun Headers.Builder.configureHeaders(): Headers.Builder = apply {
        set("user-agent", "TheBlank-Partner-Keiyoushi/1.0 (+partner; tbk-3869481e2821adc16d9c)")
        set("Authorization", "Bearer epk_1dTedOiaKevHqQcUrb8v6lKQ84lGuHzEvU7n1HM5agY")
    }

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = apply {
        addInterceptor(::retryAfter)
        addInterceptor(::resolveMedia)
        // our key allows 120 requests a minute; stay a bit under it
        rateLimit(permits = 100, period = 1.minutes, interval = 500.milliseconds)
    }

    @Volatile
    private var resumeAt = Instant.DISTANT_PAST

    private fun retryAfter(chain: Interceptor.Chain): Response {
        val request = chain.request()
        var retries = 0
        while (true) {
            val wait = resumeAt - Clock.System.now()
            if (wait.isPositive()) Thread.sleep(wait.inWholeMilliseconds)

            val response = chain.proceed(request)
            if (response.code != 429 || retries == 2) return response
            val seconds = response.header("Retry-After")?.toLongOrNull() ?: return response
            response.close()
            synchronized(this) { resumeAt = maxOf(resumeAt, Clock.System.now() + seconds.seconds) }
            retries++
        }
    }

    override fun getHomeUrl(): String = "$baseUrl/partner/login"

    override suspend fun getPopularManga(page: Int): MangasPage = getSearchMangaList(page, "", FilterList())

    override suspend fun getLatestUpdates(page: Int): MangasPage = throw UnsupportedOperationException()

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val genres = filters.firstInstanceOrNull<GenreFilter>()
        val included = genres?.included.orEmpty()
        val excluded = genres?.excluded.orEmpty()
        val types = filters.firstInstanceOrNull<TypeFilter>()?.checked.orEmpty()
        val statuses = filters.firstInstanceOrNull<StatusFilter>()?.checked.orEmpty()
        val sort = filters.firstInstanceOrNull<SortFilter>()?.state

        val series = fetchSeries()
            .distinctBy { it.uid }
            .filter { series ->
                val seriesGenres = series.genres.map { it.lowercase() }
                (query.isBlank() || (series.alternativeTitles + series.title).any { it.contains(query.trim(), ignoreCase = true) }) &&
                    seriesGenres.containsAll(included) &&
                    seriesGenres.none { it in excluded } &&
                    (types.isEmpty() || series.type?.lowercase() in types) &&
                    (statuses.isEmpty() || series.status in statuses)
            }
            .let { list ->
                when (sort?.index) {
                    1 -> list.sortedBy { it.updatedAt }
                    2 -> list.sortedBy { it.title.lowercase() }
                    else -> list.sortedBy { it.lastChapterAt }
                }
            }
            .let { if (sort?.ascending == true) it else it.reversed() }

        return MangasPage(series.map { it.toSManga() }, false)
    }

    override fun getFilterList(data: JsonElement?) = FilterList(
        SortFilter(),
        GenreFilter(),
        TypeFilter(),
        StatusFilter(),
    )

    override fun getMangaUrl(manga: SManga): String = manga.memo["slug"]?.stringOrNull
        ?.let { "$baseUrl/serie/$it" }
        ?: baseUrl.toHttpUrl().newBuilder()
            .addPathSegment("library")
            .addQueryParameter("search", manga.title)
            .toString()

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments.firstOrNull() != "serie") return null
        val slug = url.pathSegments.getOrNull(1) ?: return null
        return fetchSeries().firstOrNull { it.slug == slug }?.toSManga()
    }

    override suspend fun fetchMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate = SMangaUpdate(
        manga = {
            if (fetchDetails) {
                apiGet("$apiUrl/series/${manga.url}").parseAs<DataResponse<SeriesDto>>().data
                    .also { putCovers(listOf(it)) }
                    .toSManga()
            } else {
                manga
            }
        },
        chapters = {
            if (fetchChapters) {
                fetchAll<ChapterDto>("$apiUrl/series/${manga.url}/chapters").toSChapters(manga.memo["slug"]?.stringOrNull)
            } else {
                chapters
            }
        },
    )

    override fun getChapterUrl(chapter: SChapter): String = chapter.memo["slug"]?.stringOrNull
        ?.let { "$baseUrl/serie/$it" }
        ?: "$baseUrl/library"

    override suspend fun getPageList(chapter: SChapter): List<Page> = fetchChapterPages(chapter.url).toPages()

    private suspend fun fetchSeries(): List<SeriesDto> = fetchAll<SeriesDto>("$apiUrl/series").also(::putCovers)

    private suspend fun fetchChapterPages(uid: String): ChapterPagesDto = apiGet("$apiUrl/chapters/$uid")
        .parseAs<DataResponse<ChapterPagesDto>>().data
        .also(::putPages)

    private suspend inline fun <reified T> fetchAll(url: String): List<T> = buildList {
        val firstPage = url.toHttpUrl().newBuilder().addQueryParameter("limit", "100").build()
        var cursor: String? = null
        do {
            val pageUrl = cursor?.let { firstPage.newBuilder().addQueryParameter("cursor", it).build() } ?: firstPage
            val page = apiGet(pageUrl).parseAs<ListResponse<T>>()
            addAll(page.data)
            cursor = page.nextCursor
        } while (cursor != null)
    }

    private suspend fun apiGet(url: HttpUrl): Response {
        checkAccount()
        val response = client.get(url, Fetch.XHR, ensureSuccess = false)
        if (response.code == 404) {
            response.close()
            // A revoked or replaced account token only shows as a 404
            account = null
            checkAccount()
            return client.get(url, Fetch.XHR)
        }
        if (!response.isSuccessful) {
            response.close()
            throw HttpException(response.code)
        }
        return response
    }

    private suspend fun apiGet(url: String): Response = apiGet(url.toHttpUrl())

    private class AccountState(val cookies: Int, val signedIn: Boolean)

    @Volatile
    private var account: AccountState? = null
    private val accountMutex = Mutex()

    // /me is asked again only when the API's cookies change, e.g. after signing in via WebView
    private suspend fun checkAccount() {
        val state = account?.takeIf { it.cookies == apiCookies() } ?: accountMutex.withLock {
            account?.takeIf { it.cookies == apiCookies() } ?: run {
                val me = client.get("$apiUrl/me", Fetch.XHR).parseAs<MeDto>().account
                AccountState(apiCookies(), !me.required || me.signedIn).also { account = it }
            }
        }
        if (!state.signedIn) throw Exception("Log in via WebView")
    }

    private fun apiCookies(): Int = client.cookieJar.loadForRequest("$apiUrl/me".toHttpUrl())
        .map { "${it.name}=${it.value}" }
        .sorted()
        .hashCode()

    // Media links expire after an hour, so covers and pages get stable loopback URLs of our own
    private class MediaIds(val ids: List<String>, val fetchedAt: Instant = Clock.System.now()) {
        fun usable(notBefore: Instant) = fetchedAt >= notBefore && Clock.System.now() - fetchedAt < MEDIA_FRESH_FOR
    }

    private val covers = HashMap<String, MediaIds>()

    private val chapterPages = object : LinkedHashMap<String, MediaIds>(MAX_CHAPTERS, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, MediaIds>) = size > MAX_CHAPTERS
    }

    private val mediaFetchLock = Any()

    private fun putCovers(series: List<SeriesDto>) = synchronized(covers) {
        val now = Clock.System.now()
        series.forEach { s -> s.cover?.let { covers[s.uid] = MediaIds(listOf(it.url.mediaId()), now) } }
    }

    private fun putPages(chapter: ChapterPagesDto) = synchronized(chapterPages) {
        chapterPages[chapter.uid] = MediaIds(chapter.pageUrls.map { it.mediaId() })
    }

    private fun resolveMedia(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.url.host != LOOPBACK_HOST) return chain.proceed(request)
        val segments = request.url.pathSegments
        val uid = segments[1]
        return when (segments[0]) {
            "series" -> proceedResolved(chain, request) { coverUrl(uid, it) }
            "chapters" -> {
                val index = segments[3].toInt()
                proceedResolved(chain, request) { pageUrl(uid, index, it) }
            }
            else -> chain.proceed(request)
        }
    }

    private fun proceedResolved(chain: Interceptor.Chain, request: Request, resolve: (notBefore: Instant) -> String): Response {
        val attemptedAt = Clock.System.now()
        val response = chain.proceed(request.newBuilder().url(resolve(Instant.DISTANT_PAST)).build())
        if (response.code != 404) return response
        response.close()
        return chain.proceed(request.newBuilder().url(resolve(attemptedAt)).build())
    }

    private fun coverUrl(uid: String, notBefore: Instant): String {
        cachedCover(uid, notBefore)?.let { return it }
        synchronized(mediaFetchLock) {
            cachedCover(uid, notBefore)?.let { return it }
            runBlocking { fetchSeries() }
        }
        return cachedCover(uid, Instant.DISTANT_PAST) ?: throw IOException("Cover not found")
    }

    private fun cachedCover(uid: String, notBefore: Instant) = synchronized(covers) {
        covers[uid]?.takeIf { it.usable(notBefore) }?.ids?.single()?.let(::mediaUrl)
    }

    private fun pageUrl(uid: String, index: Int, notBefore: Instant): String {
        cachedPage(uid, index, notBefore)?.let { return it }
        synchronized(mediaFetchLock) {
            cachedPage(uid, index, notBefore)?.let { return it }
            runBlocking { fetchChapterPages(uid) }
        }
        return cachedPage(uid, index, Instant.DISTANT_PAST) ?: throw IOException("Page not found")
    }

    private fun cachedPage(uid: String, index: Int, notBefore: Instant) = synchronized(chapterPages) {
        chapterPages[uid]?.takeIf { it.usable(notBefore) }?.ids?.getOrNull(index)?.let(::mediaUrl)
    }

    private fun String.mediaId() = toHttpUrl().encodedPathSegments.last()

    private fun mediaUrl(id: String) = "$apiUrl/media/$id"
}

const val LOOPBACK_HOST = "127.0.0.1"

private val MEDIA_FRESH_FOR = 50.minutes
private const val MAX_CHAPTERS = 5
