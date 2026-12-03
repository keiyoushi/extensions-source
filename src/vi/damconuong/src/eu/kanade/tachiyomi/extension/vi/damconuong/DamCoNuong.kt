package eu.kanade.tachiyomi.extension.vi.damconuong

import android.webkit.WebResourceResponse
import eu.kanade.tachiyomi.source.model.Filter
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
import keiyoushi.utils.applicationContext
import keiyoushi.utils.asJsoup
import keiyoushi.utils.attrOrNull
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.runWebView
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.toJsonString
import keiyoushi.utils.tryParseDate
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.jsoup.nodes.Document
import java.io.File
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Base64
import java.util.Locale
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@Source
abstract class DamCoNuong : KeiSource() {
    // Scrambled pages are painted by the site's own decoder inside the WebView and spooled
    // to the cache dir; their imageUrl points at a sentinel host that this interceptor
    // serves from disk, ahead of the rate limiter.
    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = addInterceptor { chain ->
        val request = chain.request()
        if (request.url.host != CACHE_HOST) return@addInterceptor chain.proceed(request)
        val file = File(pageCacheDir, request.url.pathSegments.joinToString("/"))
        val bytes = file.takeIf(File::exists)?.readBytes()
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(if (bytes != null) 200 else 404)
            .message(if (bytes != null) "OK" else "Not Found")
            .body((bytes ?: ByteArray(0)).toResponseBody(IMAGE_MEDIA_TYPE))
            .build()
    }.rateLimit(3)

    // ============================== Popular ===============================

    override suspend fun getPopularManga(page: Int): MangasPage {
        val url = "$baseUrl/tim-kiem".toHttpUrl().newBuilder()
            .addQueryParameter("sort", "-views")
            .addQueryParameter("page", page.toString())
            .build()
        return getMangaList(url)
    }

    // =============================== Latest ===============================

    override suspend fun getLatestUpdates(page: Int): MangasPage {
        val url = "$baseUrl/tim-kiem".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())
            .build()
        return getMangaList(url)
    }

    // =============================== Search ===============================

    override suspend fun getSearchMangaList(
        page: Int,
        query: String,
        filters: FilterList,
    ): MangasPage {
        val sort = filters.firstInstanceOrNull<SortFilter>()?.toUriPart() ?: "-updated_at"
        val status = filters.firstInstanceOrNull<StatusFilter>()?.toUriPart().orEmpty()
        val searchType = filters.firstInstanceOrNull<SearchTypeFilter>()?.toUriPart() ?: "name"
        val minRating = filters.firstInstanceOrNull<MinRatingFilter>()?.toUriPart().orEmpty()
        val isAiTranslated = filters.firstInstanceOrNull<AiTranslationFilter>()?.toUriPart().orEmpty()
        val genres = filters.firstInstanceOrNull<GenreFilter>()?.state.orEmpty()

        val acceptGenres = genres
            .filter { it.state == Filter.TriState.STATE_INCLUDE }
            .joinToString(",") { it.id.toString() }
        val rejectGenres = genres
            .filter { it.state == Filter.TriState.STATE_EXCLUDE }
            .joinToString(",") { it.id.toString() }

        val url = "$baseUrl/tim-kiem".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())
            .apply {
                if (sort.isNotEmpty()) {
                    addQueryParameter("sort", sort)
                }
                if (query.isNotBlank()) {
                    addQueryParameter("filter[$searchType]", query)
                }
                if (status.isNotEmpty()) {
                    addQueryParameter("filter[status]", status)
                }
                if (minRating.isNotEmpty()) {
                    addQueryParameter("filter[min_rating]", minRating)
                }
                if (isAiTranslated.isNotEmpty()) {
                    addQueryParameter("filter[is_ai_translated]", isAiTranslated)
                }
                if (acceptGenres.isNotEmpty()) {
                    addQueryParameter("filter[accept_genres]", acceptGenres)
                }
                if (rejectGenres.isNotEmpty()) {
                    addQueryParameter("filter[reject_genres]", rejectGenres)
                }
            }
            .build()

        return getMangaList(url)
    }

    private suspend fun getMangaList(url: HttpUrl): MangasPage {
        val document = client.get(url.toString(), Fetch.DOCUMENT).asJsoup()

        val mangaCards = document.select(".manga-vertical")
        val mangas = mangaCards.mapNotNull { card ->
            val link = card.selectFirst("h3 a") ?: card.selectFirst("a[href*=/truyen/]") ?: return@mapNotNull null
            val href = link.attr("href").ifEmpty { return@mapNotNull null }
            val slug = href.toHttpUrl().encodedPath

            SManga.create().apply {
                this.url = slug
                title = link.text().trim()
                thumbnail_url = card.selectFirst(".cover-frame img, img")?.absUrl("src")?.ifEmpty { null }
            }
        }

        val hasNextPage = document.selectFirst("nav[aria-label=Pagination] a[aria-label=Next]") != null
        return MangasPage(mangas, hasNextPage)
    }

    // =============================== Details ==============================

    private fun isLoginRequired(text: String): Boolean = text.contains("\"code\":\"login_required\"") ||
        text.contains("Login required", ignoreCase = true) ||
        text.contains("Yêu cầu đăng nhập", ignoreCase = true)

    private suspend fun fetchHtmlDocument(url: String): Document {
        val response = client.get(url, Fetch.DOCUMENT, ensureSuccess = false)
        if (response.code == 403) {
            response.close()
            throw Exception("Truyện này cần đăng nhập webview bằng tài khoản phù hợp để xem")
        }
        val document = response.asJsoup()
        if (isLoginRequired(document.text())) {
            throw Exception("Truyện này cần đăng nhập webview bằng tài khoản phù hợp để xem")
        }
        return document
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        if (url.pathSegments.firstOrNull() != "truyen") return null
        val slug = url.pathSegments.getOrNull(1)?.takeIf { it.isNotBlank() } ?: return null

        val document = fetchHtmlDocument("$baseUrl/truyen/$slug")
        return parseDetailsFromHtml(document, slug)
    }

    override suspend fun fetchMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val slug = manga.url.trimStart('/').substringAfterLast('/')
        val document = fetchHtmlDocument("$baseUrl/truyen/$slug")

        return SMangaUpdate(
            manga = parseDetailsFromHtml(document, slug).apply { this.url = manga.url },
            chapters = parseChaptersFromHtml(document),
        )
    }

    private fun parseDetailsFromHtml(document: Document, slug: String): SManga = SManga.create().apply {
        url = "/truyen/$slug"
        title = document.selectFirst("h1.md-title, h1")!!.text()
        thumbnail_url = document.selectFirst(".md-cover img, .cover-frame img")?.absUrl("src")?.ifEmpty { null }
            ?: document.selectFirst("meta[property=og:image]")?.attrOrNull("content")?.ifEmpty { null }
        description = document.selectFirst(".md-synopsis p[x-ref=text], .md-synopsis p")?.text()?.trim()?.ifEmpty { null }
        author = document.select(".md-rail dt:contains(Tác giả) + dd a, .md-rail dt:contains(Tác giả) + dd span")
            .joinToString { it.text().trim() }.ifEmpty { null }
        artist = document.select(".md-rail dt:contains(Họa sĩ) + dd a, .md-rail dt:contains(Họa sĩ) + dd span")
            .joinToString { it.text().trim() }.ifEmpty { null }
        genre = document.select(".md-rail-genres a.md-chip, .md-rail dt:contains(Thể loại) + dd a.md-chip")
            .joinToString { it.text().trim() }.ifEmpty { null }
        status = when {
            document.selectFirst(".md-badge-done") != null -> SManga.COMPLETED
            document.selectFirst(".md-badge")?.text()?.contains("hoàn thành", ignoreCase = true) == true -> SManga.COMPLETED
            document.selectFirst(".md-badge-ongoing") != null -> SManga.ONGOING
            document.selectFirst(".md-badge")?.text()?.contains("đang tiến hành", ignoreCase = true) == true -> SManga.ONGOING
            else -> SManga.UNKNOWN
        }
    }

    private fun parseChaptersFromHtml(document: Document): List<SChapter> {
        val chapterLinks = document.select("ul#md-chapter-list li a.md-ch, a.md-ch")
        return chapterLinks.map { a ->
            SChapter.create().apply {
                url = a.absUrl("href").toHttpUrl().encodedPath
                name = a.selectFirst(".md-ch-title")?.text()?.trim() ?: a.text().trim()
                date_upload = parseRelativeDate(a.selectFirst(".md-ch-meta span")?.text())
            }
        }
    }

    private val numberRegex = Regex("""\d+""")
    private val dateFormat = DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.ROOT)
    private val siteZone = ZoneId.of("Asia/Ho_Chi_Minh")

    private fun parseRelativeDate(dateStr: String?): Long {
        if (dateStr.isNullOrBlank()) return 0L

        when {
            dateStr.contains("Vừa xong", ignoreCase = true) || dateStr.contains("vừa đăng", ignoreCase = true) ->
                return Clock.System.now().toEpochMilliseconds()
            dateStr.contains("Hôm nay", ignoreCase = true) ->
                return Clock.System.now().toEpochMilliseconds()
            dateStr.contains("Hôm qua", ignoreCase = true) ->
                return (Clock.System.now() - 1.days).toEpochMilliseconds()
        }

        val number = numberRegex.find(dateStr)?.value?.toIntOrNull()
            ?: return dateFormat.tryParseDate(dateStr, siteZone)

        val duration = when {
            dateStr.contains("giây") -> number.seconds
            dateStr.contains("phút") -> number.minutes
            dateStr.contains("giờ") -> number.hours
            dateStr.contains("ngày") -> number.days
            dateStr.contains("tuần") -> (number * 7).days
            dateStr.contains("tháng") -> (number * 30).days
            dateStr.contains("năm") -> (number * 365).days
            else -> return dateFormat.tryParseDate(dateStr, siteZone)
        }

        return (Clock.System.now() - duration).toEpochMilliseconds()
    }

    override fun getMangaUrl(manga: SManga): String = "$baseUrl${manga.url}"

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl${chapter.url}"

    // =============================== Related ==============================

    override val supportsRelatedMangas get() = true

    override suspend fun fetchRelatedMangaList(manga: SManga): List<SManga> {
        val slug = manga.url.trimStart('/').substringAfterLast('/')
        val response = client.get("$baseUrl/truyen/$slug", Fetch.DOCUMENT, ensureSuccess = false)
        if (response.code == 403) {
            response.close()
            return emptyList()
        }
        val document = response.asJsoup()
        if (isLoginRequired(document.text())) return emptyList()

        return document.select("section[aria-labelledby=md-related-heading] ul.md-rel li a, ul.md-rel li a").mapNotNull { a ->
            val href = a.attr("href").ifEmpty { return@mapNotNull null }
            val mangaUrl = href.toHttpUrl().encodedPath
            val title = a.selectFirst(".md-rel-name")?.text()?.trim() ?: a.text().trim()
            if (title.isEmpty()) return@mapNotNull null
            SManga.create().apply {
                url = mangaUrl
                this.title = title
                thumbnail_url = a.selectFirst(".md-thumb img, img")?.absUrl("src")?.ifEmpty { null }
            }
        }
    }

    // =============================== Pages ================================

    private val pageCaptures = LinkedHashMap<String, List<Page>>(11, 0.75f, true)
    private val captureMutex = Mutex()

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val segments = chapter.url.trimStart('/').split('/')
        if (segments.getOrNull(1).isNullOrEmpty() || segments.getOrNull(2).isNullOrEmpty()) {
            throw Exception("Invalid chapter url: ${chapter.url}")
        }

        sweepPageCache()

        val chapterUrl = getChapterUrl(chapter)
        return cachedPages(chapterUrl)
            ?: captureMutex.withLock {
                cachedPages(chapterUrl) ?: capturePages(chapterUrl).also { remember(chapterUrl, it) }
            }
    }
    private fun cachedPages(chapterUrl: String): List<Page>? = synchronized(pageCaptures) { pageCaptures[chapterUrl] }

    private fun remember(chapterUrl: String, pages: List<Page>) = synchronized(pageCaptures) {
        if (pageCaptures.size >= 10) pageCaptures.remove(pageCaptures.entries.first().key)
        pageCaptures[chapterUrl] = pages
    }

    private suspend fun capturePages(chapterUrl: String): List<Page> {
        val bridgeName = randomName()
        val errorBridgeName = randomName()
        val passName = randomName()
        val rejectName = randomName()
        val siteHost = baseUrl.toHttpUrl().host
        val siteOrigin = chapterUrl.toHttpUrl().run { "$scheme://$host" }
        val hookScript = asset("damconuong_hook.js")
            .replace("__DCN_PASS_NAME__", passName)
            .replace("__DCN_REJECT_NAME__", rejectName)
            .replace("__DCN_BRIDGE__", bridgeName)
            .replace("__DCN_ERROR_BRIDGE__", errorBridgeName)
        val captureScript = asset("damconuong_pages.js")
            .replace("__DCN_PASS_NAME__", passName)
            .replace("__DCN_REJECT_NAME__", rejectName)
        val chapterPath = chapterUrl.toHttpUrl().encodedPath.trimEnd('/')
        var injected = false

        val imageHosts = java.util.Collections.synchronizedSet(mutableSetOf<String>())

        val message = runWebView<String>(timeout = 60.seconds) {
            val emptyResponse = WebResourceResponse("text/plain", "utf-8", "".byteInputStream())
            interceptRequest { request ->
                val requestUrl = request.url?.toString()?.toHttpUrlOrNull()
                    ?: return@interceptRequest null
                val host = requestUrl.host
                val allowed = host == siteHost ||
                    host.endsWith(".$siteHost") ||
                    host == "challenges.cloudflare.com" ||
                    host.endsWith(".challenges.cloudflare.com") ||
                    imageHosts.contains(host)
                if (allowed) null else emptyResponse
            }

            webMessageBridge(bridgeName, setOf(siteOrigin)) { payload ->
                val phase = payload.parseAs<CaptureResult>()
                if (phase.phase == "list") {
                    phase.pages.orEmpty().forEach { entry ->
                        entry.src?.toHttpUrlOrNull()?.host?.let(imageHosts::add)
                    }
                    evaluateJs("window.__dcnAllow && window.__dcnAllow()")
                    return@webMessageBridge
                }
                resolve(payload)
            }
            webMessageBridge(errorBridgeName, setOf(siteOrigin)) { message ->
                reject(Exception(message))
            }

            injectAtDocumentStart(hookScript, setOf(siteOrigin))

            onPageFinished { url ->
                if (injected) return@onPageFinished
                val path = url.toHttpUrlOrNull()?.encodedPath?.trimEnd('/') ?: return@onPageFinished
                if (path != chapterPath) return@onPageFinished
                injected = true
                evaluateJs(
                    "(function(){var s=document.createElement('script');" +
                        "s.type='module';s.textContent=" + captureScript.toJsonString() + ";" +
                        "document.documentElement.appendChild(s);})()",
                )
            }
            loadUrl(chapterUrl)
        }

        val result = message.parseAs<CaptureResult>()
        if (result.error == "login") throw LoginRequiredException()
        if (result.error != null) {
            val detail = result.detail?.let { " ($it)" }?.take(MAX_DETAIL_LENGTH).orEmpty()
            throw Exception("Không tải được danh sách ảnh: ${result.error}$detail")
        }

        val entries = result.pages.orEmpty()
        if (entries.isEmpty()) throw Exception("Không tìm thấy ảnh của chương này")

        val sessionTag = randomName()
        val pages = entries.mapIndexedNotNull { index, entry ->
            val src = entry.src.orEmpty()
            val data = entry.data
            val imageUrl = when {
                data != null -> spoolPage(data, sessionTag, index) ?: return@mapIndexedNotNull null
                src.isNotBlank() -> src
                else -> return@mapIndexedNotNull null
            }
            Page(index, url = imageUrl, imageUrl = imageUrl)
        }
        if (pages.isEmpty()) throw Exception("Không tìm thấy ảnh của chương này")
        return pages
    }

    /** Writes a painted page to the cache dir and returns the sentinel URL that serves it. */
    private fun spoolPage(dataUri: String, sessionTag: String, index: Int): String? {
        val comma = dataUri.indexOf(',')
        if (comma <= 0) return null
        return runCatching {
            val bytes = Base64.getDecoder().decode(dataUri.substring(comma + 1))
            val file = File(pageCacheDir, "$sessionTag-$index.bin")
            file.writeBytes(bytes)
            "https://$CACHE_HOST/${file.name}"
        }.getOrNull()
    }

    private fun sweepPageCache() {
        val cutoff = System.currentTimeMillis() - 1.days.inWholeMilliseconds
        pageCacheDir.listFiles()?.forEach {
            if (it.name.endsWith(CACHE_FILE_SUFFIX) && it.lastModified() < cutoff) it.delete()
        }
    }

    private val pageCacheDir: File get() = applicationContext.cacheDir.apply { mkdirs() }

    private fun asset(name: String) = javaClass.getResource("/assets/$name")!!.readText()

    private fun randomName() = (1..(10..20).random())
        .map { (('a'..'z') + ('A'..'Z')).random() }
        .joinToString("")

    @Serializable
    private class CaptureEntry(
        val src: String? = null,
        val data: String? = null,
    )

    @Serializable
    private class CaptureResult(
        val phase: String? = null,
        @SerialName("p") val pages: List<CaptureEntry>? = null,
        val error: String? = null,
        val detail: String? = null,
    )

    private class LoginRequiredException : Exception("Truyện này cần đăng nhập webview bằng tài khoản phù hợp để xem")

    private companion object {
        private const val CACHE_HOST = "damconuong-cache.local"
        private const val CACHE_FILE_SUFFIX = ".bin"
        private val IMAGE_MEDIA_TYPE = "image/webp".toMediaType()
        private const val MAX_DETAIL_LENGTH = 200
    }

    // ============================== Filters ===============================

    override val supportsFilterFetching get() = true

    override suspend fun fetchFilterData(): JsonElement {
        val document = client.get("$baseUrl/tim-kiem", Fetch.DOCUMENT).asJsoup()
        val genreRegex = Regex("""toggleGenre\('([^']+)'\)""")

        val genres = document.select("button").mapNotNull { button ->
            val click = button.attr("@click").ifEmpty { button.attr("x-on:click") }
            val match = genreRegex.find(click) ?: return@mapNotNull null
            val id = match.groupValues[1].toIntOrNull() ?: return@mapNotNull null
            val name = button.text().trim().ifEmpty { return@mapNotNull null }
            GenreOption(id, name)
        }.distinctBy { it.id }

        return genres.toJsonElement()
    }

    override fun getFilterList(data: JsonElement?): FilterList = getFilters(data?.parseAs<List<GenreOption>>())
}

@Serializable
class GenreOption(
    val id: Int,
    val name: String,
)
