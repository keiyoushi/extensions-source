package eu.kanade.tachiyomi.multisrc.bfang

import eu.kanade.tachiyomi.source.model.FilterList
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
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.toJsonRequestBody
import keiyoushi.utils.tryParseDate
import keiyoushi.utils.ui.askInput
import kotlinx.serialization.json.JsonElement
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.ResponseBody.Companion.toResponseBody
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Collections
import java.util.LinkedHashMap
import java.util.Locale
import java.util.UUID
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

abstract class Bfang : KeiSource() {

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = apply {
        addInterceptor(imgxInterceptor())
        rateLimit(3)
    }

    // Server withholds the reader token when Accept-Encoding is set (OkHttp transparent
    // gzip injects "gzip"), so force identity to look like a real navigation.
    override fun Headers.Builder.configureHeaders(): Headers.Builder = set("Accept-Encoding", "identity")

    // ============================== Popular ===============================

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val url = "$baseUrl/manga".toHttpUrl().newBuilder()
            .addQueryParameter("sort", "views_desc")
            .addQueryParameter("page", page.toString())
            .build()

        return parseMangaList(client.get(url, Fetch.DOCUMENT).asJsoup())
    }

    // ============================== Latest ================================

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val url = "$baseUrl/manga".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())
            .build()

        return parseMangaList(client.get(url, Fetch.DOCUMENT).asJsoup())
    }

    private fun mangaFromElement(element: Element): SManga = SManga.create().apply {
        val linkElement = element.selectFirst("a[href^=/manga/]")!!
        setUrlWithoutDomain(linkElement.absUrl("href"))
        title = getFullListTitle(element)
        thumbnailUrl = element.selectFirst("img")?.let {
            it.absUrl("data-src").ifEmpty { it.absUrl("src") }
        }
    }

    private fun getFullListTitle(element: Element): String {
        val titleElement = element.selectFirst("h3")!!
        val titleAttr = titleElement.attr("title")
        if (titleAttr.isNotEmpty()) return titleAttr

        val titleText = titleElement.text()
        if (!titleText.endsWith("...")) return titleText

        return element.selectFirst("img")?.attr("alt")
            ?.removePrefix("Bìa ")
            ?.trim()
            ?.ifEmpty { null }
            ?: titleText
    }

    private fun parseMangaList(document: Document): MangasPage {
        val mangas = document.select("article.manga-card--list")
            .map(::mangaFromElement)
        val hasNextPage = document
            .selectFirst("nav[aria-label='Phân trang truyện'] a[aria-label='Trang sau']:not(.is-disabled)")
            ?.attr("href")
            ?.let { it != "#" }
            ?: false

        return MangasPage(mangas, hasNextPage)
    }

    // ============================== Search ================================

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = "$baseUrl/manga".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())
            .apply {
                if (query.isNotBlank()) addQueryParameter("q", query)
                filters.filterIsInstance<SelectFilter>()
                    .filter { it.value.isNotEmpty() }
                    .forEach { addQueryParameter(it.param, it.value) }
                filters.firstInstanceOrNull<GenreFilter>()?.state?.forEach {
                    when {
                        it.isIncluded() -> addQueryParameter("include", it.id)
                        it.isExcluded() -> addQueryParameter("exclude", it.id)
                    }
                }
            }
            .build()

        return parseMangaList(client.get(url, Fetch.DOCUMENT).asJsoup())
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments.firstOrNull() != "manga") return null

        val slug = url.pathSegments.getOrNull(1) ?: return null
        val manga = SManga.create().apply { setUrlWithoutDomain("/manga/$slug") }
        return getMangaUpdate(manga, emptyList(), true, false).manga()
    }

    // ============================== Details ===============================

    private fun parseMangaDetails(document: Document, manga: SManga): SManga = SManga.create().apply {
        setUrlWithoutDomain(manga.url)
        title = document.selectFirst("h1.manga-detail-title")!!.text()
        author = document.select("p.manga-detail-meta-line")
            .firstOrNull { line ->
                line.selectFirst(".manga-detail-meta-label")
                    ?.text()
                    ?.contains("Tác giả")
                    ?: false
            }
            ?.select("a.inline-link")
            ?.joinToString { it.text() }
            ?.ifEmpty { null }
        genre = document.select(".manga-detail-genre-chips a.chip")
            .joinToString { it.text() }
            .ifEmpty { null }
        description = MarkdownDescription.Builder()
            .rating(document.selectFirst(".story-rating-link b")?.text()?.toDoubleOrNull())
            .description(document.selectFirst("[data-description-content]") ?: document.selectFirst(".manga-description__text"))
            .altTitles(
                document.selectFirst(".manga-detail-meta-line--names .manga-detail-meta-value")?.text()?.split("•").orEmpty(),
                "Tên khác",
            )
            .build()
        status = parseStatus(document.selectFirst(".manga-status-pill")?.text())
        thumbnailUrl = document.selectFirst(".detail-cover img")?.absUrl("src")
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get("$baseUrl${manga.url}", Fetch.DOCUMENT).asJsoup()
        return SMangaUpdate(
            manga = parseMangaDetails(document, manga),
            chapters = if (fetchChapters) fetchChapterList(document) else chapters,
        )
    }

    private fun parseStatus(status: String?): SManga.Status = when (status) {
        "Còn tiếp" -> SManga.Status.ONGOING
        "Hoàn thành" -> SManga.Status.COMPLETED
        "Tạm dừng" -> SManga.Status.ON_HIATUS
        else -> SManga.Status.UNKNOWN
    }

    // ============================== Chapters ==============================

    private suspend fun fetchChapterList(firstDocument: Document): List<SChapter> {
        val chapters = mutableListOf<SChapter>()
        val visitedPages = mutableSetOf<String>()
        var currentPageUrl = firstDocument.location()
        var currentDocument = firstDocument

        while (visitedPages.add(currentPageUrl)) {
            chapters += parseChapterList(currentDocument)

            val nextChapterPageUrl = currentDocument.selectFirst(
                "nav[aria-label*='Phân trang chương'] a[aria-label='Trang chương sau']:not(.is-disabled)",
            )?.let { link ->
                if (link.attr("href") == "#") null else link.absUrl("href").ifEmpty { null }
            }

            if (nextChapterPageUrl == null || nextChapterPageUrl in visitedPages) break

            currentPageUrl = nextChapterPageUrl
            currentDocument = client.get(currentPageUrl, Fetch.DOCUMENT).asJsoup()
        }

        return chapters
    }

    private fun parseChapterList(document: Document): List<SChapter> = document.select("ul.chapter-list li.chapter a.chapter-link").map { element ->
        SChapter.create().apply {
            setUrlWithoutDomain(element.absUrl("href"))
            val title = element.selectFirst(".chapter-num")!!.text()
            name = if (element.selectFirst(".chapter-lock-icon") != null) "🔒 $title" else title

            val chapterTime = element.selectFirst(".chapter-time")
            val relativeDate = chapterTime?.text()
            val absoluteDate = chapterTime?.attr("title")
                ?.substringAfter("Cập nhật", missingDelimiterValue = "")
                ?.trim()
                ?.ifEmpty { null }

            dateUpload = parseRelativeDate(relativeDate).takeIf { it != 0L }
                ?: dateFormat.tryParseDate(absoluteDate)
        }
    }

    private fun parseRelativeDate(dateStr: String?): Long {
        if (dateStr.isNullOrBlank()) return 0L

        val number = numberRegex.find(dateStr)?.value?.toIntOrNull() ?: return 0L
        val duration = when {
            dateStr.contains("giây") -> number.seconds
            dateStr.contains("phút") -> number.minutes
            dateStr.contains("giờ") -> number.hours
            dateStr.contains("ngày") -> number.days
            dateStr.contains("tuần") -> (number * 7).days
            dateStr.contains("tháng") -> (number * 30).days
            dateStr.contains("năm") -> (number * 365).days
            else -> return 0L
        }

        return (Clock.System.now() - duration).toEpochMilliseconds()
    }

    // ============================== Pages =================================

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val chapterUrl = "$baseUrl${chapter.url}"
        var document = client.get(chapterUrl, Fetch.DOCUMENT).asJsoup()

        if (isCommentLocked(document)) {
            unlockByComment(chapter, document, chapterUrl)
            document = client.get(chapterUrl, Fetch.DOCUMENT).asJsoup()
            if (isCommentLocked(document)) {
                throw Exception("Không thể mở khóa chương này")
            }
        }

        val readerPages = document.selectFirst("[data-reader-lazy-pages]")
        val encryptedMedia = ImgxAccessClient.encryptedMedia(document)
        val totalPages = readerPages?.attr("data-reader-total-pages")?.toIntOrNull() ?: 0
        val accessUrl = readerPages?.attr("data-reader-imgx-access-url").orEmpty()
        val isImgx = accessUrl.isNotBlank()
        val plainUrls = plainPageUrls(document)
        val hasRealPlain = plainUrls.any { isRealPageUrl(it) }
        val shouldTryImgx = isImgx && (
            encryptedMedia.any { isRealPageUrl(it.storageKey) || isRealPageUrl(it.downloadUrl) } ||
                (!hasRealPlain && totalPages > 0)
            )

        if (shouldTryImgx) {
            try {
                val access = ImgxAccessClient(client, baseUrl, chapterUrl, document)
                val pages = access.fetchPages(encryptedMedia, totalPages)
                    .filter { isRealPageUrl(it.storageKey) && isRealPageUrl(it.downloadUrl) }
                if (pages.isNotEmpty()) {
                    pages.forEach { page ->
                        val grant = page.grant
                            ?: throw IllegalStateException("IMGX grant missing page=${page.pageIndex + 1}")
                        imgxGrants[page.downloadUrl] = grant to page.storageKey
                    }
                    return pages
                        .sortedBy { it.pageIndex }
                        .mapIndexed { index, page -> Page(index, imageUrl = page.downloadUrl) }
                }
            } catch (e: Exception) {
                if (!hasRealPlain) throw e
            }
        }

        return plainUrls
            .filter { isRealPageUrl(it) }
            .distinct()
            .mapIndexed { index, imageUrl -> Page(index, imageUrl = imageUrl) }
    }

    private fun isCommentLocked(document: Document): Boolean {
        if (document.selectFirst("[data-reader-lazy-pages], img.page-media") != null) return false
        val text = document.body().text()
        return text.contains("Bạn phải bình luận") || text.contains("yêu cầu bình luận")
    }

    private suspend fun isLoggedIn(): Boolean = client.get("$baseUrl/auth/session", Fetch.XHR, ensureSuccess = false).use { response ->
        response.isSuccessful && response.parseAs<AuthSession>().session != null
    }

    private suspend fun unlockByComment(chapter: SChapter, document: Document, chapterUrl: String) {
        if (!isLoggedIn()) {
            throw Exception(LOGIN_REQUIRED_MESSAGE)
        }

        val previousUrl = document.select("a[href*=/chapters/]")
            .firstOrNull { it.text().contains("chương trước", ignoreCase = true) }
            ?.absUrl("href")
            ?.takeIf { it.isNotBlank() }
            ?: throw Exception(LOGIN_REQUIRED_MESSAGE)

        val comment = askInput(
            title = chapter.name,
            message = "Chương này yêu cầu bình luận ở chương trước\n\nBình luận vô nghĩa tài khoản sẽ bị khoá",
            hint = "Bình luận",
        ) ?: throw Exception("Đã hủy bình luận")
        postChapterComment(previousUrl, chapterUrl, comment)
    }

    private suspend fun postChapterComment(previousChapterUrl: String, referer: String, content: String) {
        val requestId = UUID.randomUUID().toString()
        val body = CommentRequest(content, requestId).toJsonRequestBody()
        val requestHeaders = headers.newBuilder()
            .set("Accept", "application/json")
            .set("Idempotency-Key", requestId)
            .build()
        val response = client.post("$previousChapterUrl/comments", requestHeaders, Fetch.XHR.from(referer), body, ensureSuccess = false)
        if (!response.isSuccessful) {
            val code = response.code
            val errorBody = response.body.string()
            val apiError = runCatching { errorBody.parseAs<ApiError>() }.getOrNull()
            throw Exception(
                apiError?.error?.takeIf { it.isNotBlank() }
                    ?: when (code) {
                        401, 403 -> LOGIN_REQUIRED_MESSAGE
                        else -> "Không thể mở khóa chương ($code)"
                    },
            )
        }
        response.close()
    }

    private fun isRealPageUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        if (url.startsWith("data:")) return false
        val path = url.substringBefore('?')
        return !path.endsWith("/0.js") && !path.endsWith("/0.js/")
    }

    private fun plainPageUrls(document: Document): List<String> = document.select("img.page-media")
        .filterNot { element ->
            element.parents().any { parent -> parent.tagName().equals("noscript", ignoreCase = true) }
        }
        .map { element -> element.absUrl("data-src").ifEmpty { element.absUrl("src") } }
        .filter { it.isNotBlank() && !it.startsWith("data:") }

    private fun imgxInterceptor() = Interceptor { chain ->
        val request = chain.request()
        val grantEntry = imgxGrants[request.url.toString()]
            ?: return@Interceptor chain.proceed(request)
        val (grant, storageKey) = grantEntry
        val response = chain.proceed(request)
        val encrypted = response.body.use { body ->
            val source = body.source()
            source.request(Long.MAX_VALUE)
            source.buffer.readByteArray()
        }
        if (
            encrypted.size <= 13 ||
            encrypted[0] != 0x49.toByte() ||
            encrypted[1] != 0x4D.toByte() ||
            encrypted[2] != 0x47.toByte() ||
            encrypted[3] != 0x58.toByte()
        ) {
            return@Interceptor response.newBuilder()
                .body(encrypted.toResponseBody(response.body.contentType()))
                .build()
        }
        val webp = ImgxCrypto.decodeProtectedPage(encrypted, grant, storageKey)
        response.newBuilder()
            .body(webp.toResponseBody("image/webp".toMediaType()))
            .build()
    }

    private val imgxGrants = Collections.synchronizedMap(
        object : LinkedHashMap<String, Pair<ImgxGrant, String>>(100, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<ImgxGrant, String>>?): Boolean = size > 100
        },
    )

    // ============================== Filters ===============================

    override val supportsFilterFetching get() = true

    override suspend fun fetchFilterData(): JsonElement {
        val form = client.get("$baseUrl/manga", Fetch.DOCUMENT).asJsoup()
            .selectFirst("form[data-manga-catalog-form]")!!
        val selects = form.select("label.filter-field:has(select)").map { label ->
            val select = label.selectFirst("select")!!
            SelectData(
                title = label.selectFirst("span")!!.text(),
                param = select.attr("name"),
                options = select.select("option").map {
                    FilterOption(it.text().replace(optionCountRegex, ""), it.attr("value"))
                },
            )
        }
        val genres = form.select(".filter-option[data-genre]")
            .mapNotNull { element ->
                val id = element.attr("data-genre").takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                val name = element.selectFirst(".filter-name")?.text()?.takeIf { it.isNotEmpty() }
                    ?: return@mapNotNull null
                FilterOption(name, id)
            }
            .distinctBy { it.value }
        return FilterData(selects, genres).toJsonElement()
    }

    override fun getFilterList(data: JsonElement?): FilterList {
        val filterData = data?.parseAs<FilterData>() ?: return FilterList()
        return FilterList(
            filterData.selects.map(::SelectFilter) +
                listOfNotNull(filterData.genres.takeIf { it.isNotEmpty() }?.let(::GenreFilter)),
        )
    }

    // =============================== Related ==============================

    override val supportsRelatedMangas get() = true

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> {
        val document = client.get("$baseUrl${manga.url}", Fetch.DOCUMENT).asJsoup()
        return listOf("manga-related-author-title", "manga-related-similar-title")
            .flatMap { sectionId ->
                document.selectFirst("section[aria-labelledby=$sectionId]")
                    ?.select("article.manga-related-card")
                    ?.mapNotNull { card -> relatedMangaFromElement(card) }
                    .orEmpty()
            }
            .distinctBy { it.url }
    }

    private fun relatedMangaFromElement(card: Element): SManga? {
        val link = card.selectFirst("a.manga-related-card__link[href^=/manga/]") ?: return null
        val title = card.selectFirst("h3")?.text()?.takeIf { it.isNotEmpty() } ?: return null
        return SManga.create().apply {
            setUrlWithoutDomain(link.absUrl("href"))
            this.title = title
            thumbnailUrl = card.selectFirst("img")?.absUrl("src")
        }
    }

    private val dateFormat = DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.ROOT).withZone(ZoneId.of("Asia/Ho_Chi_Minh"))
    private val numberRegex = Regex("""\d+""")
    private val optionCountRegex = Regex("""\s*\(\d+\)$""")
}

private const val LOGIN_REQUIRED_MESSAGE = "Chương này cần đăng nhập webview bằng tài khoản phù hợp để xem"
