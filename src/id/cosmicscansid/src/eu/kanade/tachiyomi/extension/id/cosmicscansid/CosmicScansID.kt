package eu.kanade.tachiyomi.extension.id.cosmicscansid

import android.util.LruCache
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.post
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.getTurnstileToken
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonRequestBody
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Builder
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import okio.IOException
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

@Source
abstract class CosmicScansID : KeiSource() {

    private val apiUrl = "https://cdncid.csmcscns.id/v1/manga"

    private val imageEndpoint = "$apiUrl/img/r".toHttpUrl()

    // Next page's cursor and the listing it belongs to
    private var nextCursor: Pair<String, String>? = null

    private val imageSessions = LruCache<String, ImageSession>(16)

    private val imageSessionMutex = Mutex()

    private var failedImageSession: FailedImageSession? = null

    private var imageConfig: ImageConfig? = null

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = addInterceptor(::imageInterceptor)
        .rateLimit(3, 1.seconds)

    // URL compat: handle old "/manga/slug" and new "/series/slug"
    private fun SManga.slug(): String = url
        .removePrefix("/manga/")
        .removePrefix("/series/")
        .trimEnd('/')

    override suspend fun getPopularMangaList(page: Int): MangasPage = browse("popular", page) {
        addQueryParameter("order_by", "popular")
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage = browse("update", page) {
        addQueryParameter("order_by", "update")
    }

    override suspend fun getSearchMangaList(
        page: Int,
        query: String,
        filters: FilterList,
    ): MangasPage {
        if (query.isNotEmpty()) {
            val url = "$apiUrl/search".toHttpUrl().newBuilder()
                .addQueryParameter("limit", "48")
                .addQueryParameter("q", query)
                .build()
            val result = client.get(url, Fetch.XHR).parseAs<MangaListResponse>()
            return MangasPage(result.data.map { it.toSManga() }, false)
        }

        return browse(searchKey(filters), page) { addFilters(filters) }
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val firstSegment = url.pathSegments.firstOrNull()
        if (firstSegment != "series" && firstSegment != "manga") return null
        val slug = url.pathSegments.getOrNull(1)?.takeIf { it.isNotEmpty() } ?: return null
        return mangaDetail(slug).toSMangaDetails(slug).apply { initialized = true }
    }

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl/chapter/${chapter.url.substringAfterLast('/')}"

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val slug = manga.slug()
        val data = mangaDetail(slug)
        val parsedChapters = data.chapters.orEmpty()
            .filter { it.redirectLink.isNullOrEmpty() }
            .map { it.toSChapter() }
        return SMangaUpdate(
            manga = data.toSMangaDetails(slug),
            chapters = parsedChapters,
        )
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val slug = chapter.url.substringAfterLast('/')
        val data = client.get("$apiUrl/readingPage/$slug", Fetch.XHR).parseAs<ReadingPageResponse>().data
        if (!data.redirectLink.isNullOrEmpty()) return emptyList()
        val session = imageSession(slug, fallbackPageCount = data.chapters.orEmpty().size)
        return List(session.pageCount) { Page(it, imageUrl = "$imageEndpoint#$slug:$it") }
    }

    // Stable page urls: the site's image tokens expire within minutes of being minted
    private fun imageInterceptor(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val target = request.url.fragment
        if (target == null || request.url.host != imageEndpoint.host || request.url.encodedPath != imageEndpoint.encodedPath) return chain.proceed(request)
        val slug = target.substringBeforeLast(':')
        val index = target.substringAfterLast(':').toInt()

        val session = requestImageSession(slug, rejected = null)
        val response = chain.proceed(request.newBuilder().url(session.imageUrl(slug, index)).build())
        if (response.code != 403) return response

        response.close()
        val renewed = requestImageSession(slug, rejected = session)
        return chain.proceed(request.newBuilder().url(renewed.imageUrl(slug, index)).build())
    }

    private fun requestImageSession(slug: String, rejected: ImageSession?): ImageSession = try {
        runBlocking { imageSession(slug, rejected, rejected?.pageCount ?: 0) }
    } catch (e: IOException) {
        throw e
    } catch (e: Exception) {
        throw IOException(e.message, e)
    }

    // One session per chapter like the site's reader; a failed solve replays for 10 s
    private suspend fun imageSession(
        slug: String,
        rejected: ImageSession? = null,
        fallbackPageCount: Int = 0,
    ): ImageSession = imageSessionMutex.withLock {
        imageSessions[slug]?.takeIf { it !== rejected }?.let { return it }

        val now = Clock.System.now()
        failedImageSession
            ?.takeIf { it.slug == slug && now - it.failedAt < 10.seconds }
            ?.let { throw it.error }

        try {
            val config = imageConfig?.takeIf { rejected == null }
                ?: client.get("$apiUrl/img/config", Fetch.XHR).parseAs<ImageConfigResponse>().data.also { imageConfig = it }
            // "dev-bypass" is the site reader's token while protection is off
            val token = if (config.protectionEnabled) getTurnstileToken(baseUrl, config.turnstileSiteKey, cData = slug.replace(INVALID_CDATA, "_").take(255)) else "dev-bypass"
            val keys = ImageSessionKeys()
            val body = ImageSessionRequest(token, slug, keys.publicKey, keys.deviceKey).toJsonRequestBody()
            val sealed = client.post("$apiUrl/img/session", Fetch.XHR, body = body).parseAs<ImageSessionResponse>().data
            keys.open(sealed, fallbackPageCount).also { imageSessions.put(slug, it) }
        } catch (e: Exception) {
            failedImageSession = FailedImageSession(slug, now, e)
            throw e
        }
    }

    private fun ImageSession.imageUrl(slug: String, index: Int): String = "$apiUrl/img/r/${token(slug, index)}"

    private class FailedImageSession(val slug: String, val failedAt: Instant, val error: Exception)

    override fun getFilterList(data: JsonElement?): FilterList = getCosmicScansIDFilterList()

    private suspend fun mangaDetail(slug: String): MangaDetailDto = client.get("$apiUrl/mangaDetail/$slug", Fetch.XHR).parseAs<MangaDetailResponse>().data

    private suspend fun browse(key: String, page: Int, params: Builder.() -> Unit): MangasPage {
        val url = "$apiUrl/filter".toHttpUrl().newBuilder()
            .addQueryParameter("limit", PAGE_SIZE.toString())
            .apply(params)
        if (page > 1) {
            val cursor = nextCursor?.takeIf { it.first == key } ?: return MangasPage(emptyList(), false)
            url.addQueryParameter("after", cursor.second)
        }
        val result = client.get(url.build(), Fetch.XHR).parseAs<MangaListResponse>()
        nextCursor = result.cursor?.nextCursor?.let { key to it }
        return MangasPage(result.data.map { it.toSManga() }, result.cursor?.hasNext == true)
    }

    private fun Builder.addFilters(filters: FilterList): Builder = apply {
        filters.firstInstanceOrNull<OrderFilter>()?.value
            ?.let { addQueryParameter("order_by", it) }

        filters.firstInstanceOrNull<StatusFilter>()?.value
            ?.let { addQueryParameter("release_status", it) }

        filters.firstInstanceOrNull<TypeFilter>()?.value
            ?.let { addQueryParameter("type_manga", it) }

        filters.firstInstanceOrNull<ProjectFilter>()?.value
            ?.let { addQueryParameter("is_project", it) }

        filters.firstInstanceOrNull<GenreFilter>()?.state.orEmpty()
            .filter { it.state }
            .forEach { addQueryParameter("genres_slug", it.slug) }
    }

    private fun searchKey(filters: FilterList): String = listOf(
        filters.firstInstanceOrNull<OrderFilter>()?.value.orEmpty(),
        filters.firstInstanceOrNull<StatusFilter>()?.value.orEmpty(),
        filters.firstInstanceOrNull<TypeFilter>()?.value.orEmpty(),
        filters.firstInstanceOrNull<ProjectFilter>()?.value.orEmpty(),
        filters.firstInstanceOrNull<GenreFilter>()?.state.orEmpty()
            .filter { it.state }.joinToString(",") { it.slug },
    ).joinToString(":")

    companion object {
        private const val PAGE_SIZE = 24
        private val INVALID_CDATA = Regex("[^A-Za-z0-9_-]")
    }
}
