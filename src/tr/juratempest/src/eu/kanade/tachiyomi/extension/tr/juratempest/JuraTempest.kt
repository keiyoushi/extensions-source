package eu.kanade.tachiyomi.extension.tr.juratempest

import android.util.LruCache
import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.fetch
import keiyoushi.network.get
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.extractNextJs
import keiyoushi.utils.getTurnstileToken
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonRequestBody
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okio.IOException
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

@Source
abstract class JuraTempest : KeiSource() {

    override val supportsFilterFetching = true

    override val supportsRelatedMangas = true

    private val apiUrl get() = "$baseUrl/api/v1"

    private var nextCursor: String? = null

    private val readerSessions = LruCache<String, ReaderSession>(16)

    private var failedSession: FailedSession? = null

    private var humanPass: String? = null

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = addInterceptor(::pageInterceptor)

    override suspend fun getPopularMangaList(page: Int): MangasPage = getMangaList(page) { addQueryParameter("sort", "popular") }

    override suspend fun getLatestMangaList(page: Int): MangasPage = getMangaList(page) { addQueryParameter("sort", "latest") }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage = getMangaList(page) {
        if (query.isNotBlank()) addQueryParameter("q", query.trim())
        filters.filterIsInstance<UrlFilter>().forEach { it.addTo(this) }
    }

    private suspend fun getMangaList(page: Int, parameters: HttpUrl.Builder.() -> Unit): MangasPage {
        if (page == 1) nextCursor = null

        val url = "$apiUrl/manga".toHttpUrl().newBuilder()
            .apply(parameters)
            .addQueryParameter("limit", "100")
            .apply { nextCursor?.let { addQueryParameter("cursor", it) } }
            .build()
        val list = client.get(url, Fetch.XHR).parseAs<MangaListDto>()
        nextCursor = list.nextCursor

        return MangasPage(list.items.map { it.toSManga(baseUrl) }, nextCursor != null)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        if (url.pathSegments[0] !in setOf("manga", "read")) return null
        val slug = url.pathSegments.getOrNull(1)?.ifEmpty { null } ?: return null

        return getDetails(slug).apply { initialized = true }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val slug = manga.slug

        return SMangaUpdate(
            manga = { if (fetchDetails) getDetails(slug) else manga },
            chapters = {
                if (fetchChapters) {
                    client.get("$apiUrl/manga/$slug/chapters", Fetch.XHR)
                        .parseAs<List<ChapterDto>>()
                        .map { it.toSChapter(slug) }
                } else {
                    chapters
                }
            },
        )
    }

    private suspend fun getDetails(slug: String): SManga = client.get("$apiUrl/manga/$slug", Fetch.XHR)
        .parseAs<MangaDto>()
        .toSMangaDetails(baseUrl)

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> = client.get(getMangaUrl(manga), Fetch.DOCUMENT)
        .extractNextJs<MangaListDto>()
        ?.items.orEmpty()
        .map { it.toSManga(baseUrl) }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val reader = client.get(getChapterUrl(chapter), Fetch.DOCUMENT)
            .extractNextJs<ReaderDto> { it is JsonObject && "pages" in it && "mangaSlug" in it }!!

        return reader.imageUrls(baseUrl).mapIndexed { index, url -> Page(index, imageUrl = url) }
    }

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/manga/${manga.slug}"

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl/read/${chapter.url.removePrefix(OLD_URL_PREFIX)}"

    // The first version stored /explore/<slug>
    private val SManga.slug get() = url.removePrefix(OLD_URL_PREFIX)

    override suspend fun fetchFilterData(): JsonElement = client.get("$apiUrl/genres", Fetch.XHR).parseAs()

    override fun getFilterList(data: JsonElement?) = FilterList(
        buildList {
            add(SortFilter())
            data?.parseAs<List<GenreDto>>()?.let {
                add(GenreFilter(it.sortedBy { genre -> genre.turkishName }))
                add(IncludeModeFilter())
                add(ExcludeModeFilter())
            }
            add(StatusFilter())
            add(DemographicFilter())
            add(RatingFilter())
            add(OriginFilter())
            add(YearFilter())
            add(AuthorFilter())
            add(ArtistFilter())
        },
    )

    private fun pageInterceptor(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (!request.url.encodedPath.startsWith("/media/manga/")) return chain.proceed(request)
        val chapterId = request.url.queryParameter("c")!!

        var refused: ReaderSession? = null
        repeat(2) {
            val session = readerSession(chapterId, refused)
            val response = chain.proceed(session.sign(request))
            if (!response.isRefused) return session.decrypt(response)

            response.close()
            refused = session
        }
        throw IOException("Site sayfayı vermedi, daha sonra tekrar deneyin")
    }

    // The site answers most refused pages with 200 and a stand-in image
    private val Response.isRefused get() = code == 403 || header("X-Media-Refused") != null

    @Synchronized
    private fun readerSession(chapterId: String, refused: ReaderSession?): ReaderSession {
        readerSessions[chapterId]?.takeIf { it !== refused }?.let { return it }

        // One failed check stands for all pages of the chapter
        failedSession
            ?.takeIf { it.chapterId == chapterId && Clock.System.now() - it.failedAt < 10.seconds }
            ?.let { throw it.error }

        return try {
            // The app keeps page lists longer than their signed urls last
            val imageUrls = if (refused == null) emptyList() else fetchImageUrls(chapterId)
            openReaderSession(chapterId, imageUrls).also { readerSessions.put(chapterId, it) }
        } catch (e: Exception) {
            val error = e as? IOException ?: IOException(e.message, e)
            failedSession = FailedSession(chapterId, Clock.System.now(), error)
            throw error
        }
    }

    private fun openReaderSession(chapterId: String, imageUrls: List<String>): ReaderSession {
        val exchange = KeyExchange()

        var response = postChapterKey(chapterId, ChapterKeyRequest(exchange.publicKey, pass = humanPass, turnstile = null))
        if (response.code == 403) {
            val siteKey = response.parseAs<ChapterKeyErrorDto>().humanCheck ?: throw HttpException(403)
            val token = runBlocking { getTurnstileToken(baseUrl, siteKey, action = "chapter", cData = chapterId) }
            response = postChapterKey(chapterId, ChapterKeyRequest(exchange.publicKey, pass = null, turnstile = token))
        }

        val dto = response.ensureSuccess().parseAs<ChapterKeyDto>()
        dto.pass?.let { humanPass = it }
        return ReaderSession(dto.readerPass, exchange.unwrap(dto), imageUrls)
    }

    private fun postChapterKey(chapterId: String, key: ChapterKeyRequest): Response = executeXhr("$apiUrl/chapters/$chapterId/key") { post(key.toJsonRequestBody()) }

    private fun fetchImageUrls(chapterId: String): List<String> = executeXhr("$apiUrl/chapters/$chapterId")
        .ensureSuccess()
        .parseAs<ReaderDto>()
        .imageUrls(baseUrl)

    // Blocking: async calls would queue behind the page loads that wait for them
    private fun executeXhr(url: String, configure: Request.Builder.() -> Unit = {}): Response = client.newCall(
        Request.Builder().url(url).headers(headers).apply(configure).fetch(Fetch.XHR).build(),
    ).execute()

    private fun Response.ensureSuccess(): Response {
        if (isSuccessful) return this
        close()
        throw HttpException(code)
    }

    private class FailedSession(val chapterId: String, val failedAt: Instant, val error: IOException)

    companion object {
        private const val OLD_URL_PREFIX = "/explore/"
    }
}
