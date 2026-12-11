package eu.kanade.tachiyomi.extension.tr.golgebahcesi

import android.util.Base64
import android.webkit.WebResourceResponse
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.TURNSTILE_AREA
import keiyoushi.utils.parseAs
import keiyoushi.utils.runWebView
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.toJsonString
import keiyoushi.utils.tryParse
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.ByteArrayInputStream
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlin.time.TimeMark
import kotlin.time.TimeSource

@Source
abstract class GolgeBahcesi : KeiSource() {

    private val apiBaseUrl get() = "https://api.${baseUrl.toHttpUrl().host}/api"

    override suspend fun getPopularMangaList(page: Int) = getSearchMangaList(page, "", SortFilter.POPULAR)

    override suspend fun getLatestMangaList(page: Int) = getSearchMangaList(page, "", SortFilter.LATEST)

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments[0] != "manga") return null
        val slug = url.pathSegments.getOrNull(1)?.takeIf { it.isNotEmpty() } ?: return null
        return getSeries(slug).apply { initialized = true }
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = "$apiBaseUrl/series".toHttpUrl().newBuilder().apply {
            addQueryParameter("page", page.toString())
            addQueryParameter("limit", "24")
            if (query.isNotEmpty()) addQueryParameter("search", query)

            filters.forEach { filter ->
                when (filter) {
                    is SortFilter -> addQueryParameter("sort", filter.toUriPart())
                    is StatusFilter -> filter.toUriPart()?.let { addQueryParameter("status", it) }
                    is TypeFilter -> filter.toUriPart()?.let { addQueryParameter("type", it) }
                    is GenreFilter -> filter.toUriPart()?.let { addQueryParameter("genre", it) }
                    is MinChaptersFilter -> filter.state.takeIf { it.isNotEmpty() }?.let { addQueryParameter("minChapters", it) }
                    else -> {}
                }
            }
        }.build()

        val result = client.get(url, Fetch.XHR).parseAs<SeriesListResponse>()
        val mangas = result.data.map { it.toSManga() }
        val hasNextPage = result.pagination.currentPage < result.pagination.totalPages
        return MangasPage(mangas, hasNextPage)
    }

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/manga/${manga.url}"

    override val supportsRelatedMangas = true

    override suspend fun getRelatedMangaList(manga: SManga) = client.get(
        "$apiBaseUrl/recommendations/series/${manga.url}/similar",
        Fetch.XHR,
    ).parseAs<Recommended>().recommendations.map { it.toSManga() }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate = SMangaUpdate(
        manga = { if (fetchDetails) getSeries(manga.url) else manga },
        chapters = {
            if (fetchChapters) {
                client.get("$apiBaseUrl/series/${manga.url}/chapters", Fetch.XHR).parseAs<List<ChapterDto>>().map { chapter ->
                    SChapter(
                        url = "/${chapter.id}/${chapter.seriesSlug}/${chapter.slug}",
                        name = chapter.title,
                        chapterNumber = chapter.number,
                        dateUpload = Instant.tryParse(chapter.releaseDate ?: chapter.createdAt),
                    )
                }
            } else {
                chapters
            }
        },
    )

    private suspend fun getSeries(slug: String) = client.get("$apiBaseUrl/series/$slug", Fetch.XHR).parseAs<SeriesDto>().toSManga()

    // Stored as /<id>/<series slug>/<chapter slug>
    private val SChapter.pathSegments get() = "$baseUrl$url".toHttpUrl().pathSegments

    override fun getChapterUrl(chapter: SChapter): String {
        val segments = chapter.pathSegments
        return "$baseUrl/manga/${segments[1]}/bolum/${segments[2]}"
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val chapterId = chapter.pathSegments[0]
        val dto = client.get("$apiBaseUrl/chapters/$chapterId", Fetch.XHR).parseAs<ChapterDto>()
        if (dto.isLocked) return emptyList()
        return when (dto.deliverySystem) {
            null, "legacy" -> dto.pages.orEmpty().map { Page(it.index, imageUrl = it.url) }
            "secure" -> captureSecurePages(getChapterUrl(chapter)).mapIndexed { index, data ->
                val imageUrl = HttpUrl.Builder().scheme("https").host(PAGE_HOST)
                    .addPathSegment(index.toString())
                    .fragment(data)
                    .build()
                Page(index, imageUrl = imageUrl.toString())
            }
            else -> throw Exception("Desteklenmeyen bölüm türü: ${dto.deliverySystem}")
        }
    }

    // Secure chapters decoded by the site's reader
    private suspend fun captureSecurePages(chapterUrl: String): List<String> {
        val bridge = randomName()
        val channel = randomName()
        val workerHook = "(${asset("worker_hook.js")})(${channel.toJsonString()});\n"
        val bootstrap = "(${asset("reader_capture.js")})(window.$bridge, ${channel.toJsonString()}, ${workerHook.toJsonString()});"

        val siteHost = baseUrl.toHttpUrl().host
        val count = AtomicInteger()
        var checkSeenAt: TimeMark? = null
        return runWebView(timeout = 2.minutes) {
            domStorageEnabled = true
            userAgent = headers["User-Agent"]!!

            val pages = ConcurrentHashMap<Int, String>()

            interceptRequest { request ->
                val host = request.url.host
                when {
                    host == null || host == siteHost || host.endsWith(".$siteHost") || host == "challenges.cloudflare.com" -> null
                    else -> WebResourceResponse("text/plain", null, 403, "Blocked", null, ByteArrayInputStream(ByteArray(0)))
                }
            }
            webMessageBridge(bridge, setOf(baseUrl)) { message ->
                val data = message.substringAfter(':')
                when (message.substringBefore(':')) {
                    "count" -> count.set(data.toInt())
                    "page" -> {
                        val index = data.substringBefore(',').toInt()
                        require(index in 0 until count.get())
                        pages[index] = data.substringAfter("base64,")
                        if (pages.size == count.get()) resolve(List(pages.size) { pages.getValue(it) })
                    }
                    "error" -> reject(Exception(data))
                }
            }
            injectAtDocumentStart(bootstrap, setOf(baseUrl))
            poll(1.seconds) {
                evaluateJs(CHECK_PENDING) { pending ->
                    if (pending == "true") {
                        // Usually passes by itself within a few seconds
                        val seenAt = checkSeenAt ?: TimeSource.Monotonic.markNow().also { checkSeenAt = it }
                        // Not shown, so no one can tap it
                        if (seenAt.elapsedNow() > SHOW_AFTER && !showToUser(TURNSTILE_AREA) && seenAt.elapsedNow() > CHECK_WAIT) {
                            reject(Exception("Turnstile doğrulaması geçilemedi, tekrar deneyin"))
                        }
                    } else if (checkSeenAt != null) {
                        checkSeenAt = null
                        hideFromUser()
                    }
                }
            }

            loadUrl(chapterUrl)
        }
    }

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = addInterceptor { chain ->
        val request = chain.request()
        if (request.url.host != PAGE_HOST) return@addInterceptor chain.proceed(request)
        val data = request.url.fragment ?: throw IOException("Sayfa verisi eksik, bölüm önbelleğini temizleyip tekrar deneyin")
        val image = Base64.decode(data, Base64.DEFAULT)
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(image.toResponseBody())
            .build()
    }

    private fun asset(name: String) = javaClass.getResource("/assets/$name")!!.readText()

    private fun randomName() = List(12) { ('a'..'z').random() }.joinToString("")

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData() = client.get("$apiBaseUrl/genres", Fetch.XHR)
        .parseAs<List<Genre>>()
        .toJsonElement()

    override fun getFilterList(data: JsonElement?) = FilterList(
        listOf(
            SortFilter(),
            StatusFilter(),
            TypeFilter(),
            MinChaptersFilter(),
        ) + listOfNotNull(
            data?.parseAs<List<Genre>>()?.map { it.name to it.slug }
                ?.takeIf { it.isNotEmpty() }
                ?.let(::GenreFilter),
        ),
    )

    companion object {
        private const val PAGE_HOST = "golgebahcesi-pages.local"
        private val SHOW_AFTER = 5.seconds
        private val CHECK_WAIT = 30.seconds
        private const val CHECK_PENDING = """document.querySelector('input[name="cf-turnstile-response"]')?.value === ''"""
    }
}
