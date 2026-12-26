package eu.kanade.tachiyomi.extension.vi.luvevaland

import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.comicTypeLanguage
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.parseCount
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Source
abstract class LuvEvaLand : KeiSource() {
    override fun OkHttpClient.Builder.configureClient() = addInterceptor(::reloadAfterCookie).rateLimit(3)

    // A first visit gets a 403 that sets a cookie and reloads; the cookie jar has it by now, so retry once
    private fun reloadAfterCookie(chain: Interceptor.Chain): Response {
        val response = chain.proceed(chain.request())
        if (response.code == 403 && response.header("Set-Cookie") != null && "window.location.href" in response.peekBody(1024).string()) {
            response.close()
            return chain.proceed(chain.request())
        }
        return response
    }

    // The site sometimes redirects manga/chapter pages to an ad interstitial at
    // /un-lock?link=<target>. Follow the target ourselves when that happens.
    private suspend fun getDocument(url: String): Document {
        val response = client.get(url, Fetch.DOCUMENT)
        val responseUrl = response.request.url
        if (responseUrl.pathSegments.firstOrNull() != "un-lock") {
            return response.asJsoup()
        }

        val target = responseUrl.queryParameter("link")
        response.close()
        if (target.isNullOrEmpty()) {
            throw Exception("Blocked by unlock page")
        }
        return client.get(target, Fetch.DOCUMENT).asJsoup()
    }

    // ============================== Popular ===============================

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val document = getDocument("$baseUrl/truyen-tranh")

        val mangas = document.select("#total-tab-content .comic-item")
            .mapNotNull(::popularMangaFromElement)
            .distinctBy { it.url }

        return MangasPage(mangas, hasNextPage = false)
    }

    private fun popularMangaFromElement(element: Element): SManga? {
        val mangaLinkElement = element.select("a[href*=/truyen-tranh/]")
            .firstOrNull {
                val href = it.absUrl("href")
                href.isNotEmpty() && !chapterUrlRegex.containsMatchIn(href)
            }
            ?: return null

        val mangaTitle = element.selectFirst("a.comic-name")!!.text()

        return SManga(
            url = mangaLinkElement.absUrl("href").toHttpUrlOrNull()?.encodedPath ?: return null,
            title = mangaTitle,
            thumbnailUrl = normalizeThumbnail(extractImageUrl(element.selectFirst(".comic-img img, img"))),
        )
    }

    // ============================== Latest ================================

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val url = "$baseUrl/danh-sach-chuong-moi-cap-nhat".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())
            .build()
        val document = getDocument(url.toString())

        val mangas = document.select(".home__lg-book .book-vertical__item")
            .mapNotNull(::latestMangaFromElement)
            .distinctBy { it.url }

        val hasNextPage = document.selectFirst("ul.pagination a[rel=next]") != null
        return MangasPage(mangas, hasNextPage)
    }

    private fun latestMangaFromElement(element: Element): SManga? {
        val mangaLinkElement = element.selectFirst(".book__lg-title a[href*=/truyen-tranh/], .book__lg-image a[href*=/truyen-tranh/]")
            ?: return null

        val mangaUrl = mangaLinkElement.absUrl("href")
        if (!mangaPathRegex.containsMatchIn(mangaUrl)) return null

        val mangaTitle = element.selectFirst(".book__lg-title a")!!.text()

        return SManga(
            url = mangaUrl.toHttpUrlOrNull()?.encodedPath ?: return null,
            title = mangaTitle,
            thumbnailUrl = normalizeThumbnail(extractImageUrl(element.selectFirst(".book__lg-image img, img"))),
        )
    }

    // ============================== Search ================================

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = "$baseUrl/tim-kiem".toHttpUrl().newBuilder().apply {
            addQueryParameter("page", page.toString())
            addQueryParameter("comic_type", "1")
            if (query.isNotEmpty()) addQueryParameter("s", query)
            filters.firstInstanceOrNull<TagFilter>()?.state
                ?.filter { it.state }
                ?.forEach { addQueryParameter("genres[]", it.id) }
        }.build()
        val document = getDocument(url.toString())
        val mangas = document.select("table.book__list tr.book__list-item")
            .mapNotNull(::searchMangaFromRow)
            .distinctBy { it.url }

        val hasNextPage = document.selectFirst("ul.pagination a[rel=next]") != null
        return MangasPage(mangas, hasNextPage)
    }

    private fun searchMangaFromRow(element: Element): SManga? {
        val linkElement = element.selectFirst("td.book__list-name a[href], td.book__list-image a[href]") ?: return null
        val mangaUrl = linkElement.absUrl("href")
        if (!mangaPathRegex.containsMatchIn(mangaUrl)) return null

        val mangaTitle = element.selectFirst("td.book__list-name a")!!.text()

        return SManga(
            url = mangaUrl.toHttpUrlOrNull()?.encodedPath ?: return null,
            title = mangaTitle,
            thumbnailUrl = normalizeThumbnail(extractImageUrl(element.selectFirst("td.book__list-image img, img"))),
        )
    }

    // ============================== Details ===============================

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments.firstOrNull() != "truyen-tranh") return null

        val slug = url.pathSegments.getOrNull(1) ?: return null
        val document = getDocument("$baseUrl/truyen-tranh/$slug")
        return parseMangaDetails(document, "/truyen-tranh/$slug").apply { initialized = true }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = if (fetchDetails || fetchChapters) getDocument("$baseUrl${manga.url}") else null
        return SMangaUpdate(
            manga = {
                if (fetchDetails && document != null) parseMangaDetails(document, manga.url) else manga
            },
            chapters = {
                if (fetchChapters && document != null) {
                    parseChapterList(document, scanlatorsFromDocument(document))
                } else {
                    chapters
                }
            },
        )
    }

    private fun scanlatorsFromDocument(document: Document): List<String> = document
        .select(".book__detail-text")
        .firstOrNull { it.selectFirst("span")?.text()?.trimEnd(':') == "Chuyển ngữ" }
        ?.select("a")
        ?.mapNotNull { it.text().takeIf(String::isNotEmpty) }
        .orEmpty()
        .distinct()

    private fun parseMangaDetails(document: Document, url: String): SManga {
        val detailElement = document.selectFirst(".book__detail-container, .book__detail-contain, .comic-info")
        val titleElement = detailElement?.selectFirst(".book__detail-name, .comic-name-detail, .comic-name")
            ?: document.selectFirst(".book__detail-name, .comic-name-detail, .comic-name")
        val thumbnailElement = detailElement?.selectFirst(".book__detail-image img[alt], .comic-image img[alt], img[alt]")
            ?: document.selectFirst(".book__detail-image img[alt], .comic-image img[alt]")
        val genres = (detailElement ?: document).select(".book__detail-text:matchesOwn((?i)^\\s*Tag:) a[href*=/the-loai/], a[href*=/the-loai/]")
            .map { it.text() }
            .filter { it.isNotEmpty() }
        val ratingScore = document.selectFirst(".comic-score")?.text()?.replace(',', '.')?.toDoubleOrNull()
        val voteCount = document.select(".star-count").mapNotNull { it.text().parseCount() }.sum()
        val rating = if (ratingScore != null && ratingScore > 0 && voteCount > 0) {
            SManga.Rating.of(ratingScore, 5, voteCount)
        } else {
            null
        }

        return SManga(
            url = url,
            title = titleElement!!.text(),
            thumbnailUrl = normalizeThumbnail(extractImageUrl(thumbnailElement)),
            author = detailElement?.selectFirst(".book__detail-text:matchesOwn((?i)^\\s*Tác giả:) a, .comic-author a")
                ?.text()
                ?: detailElement?.selectFirst(".book__detail-text:matchesOwn((?i)^\\s*Tác giả:), .comic-author")
                    ?.text()
                    ?.substringAfter(": "),
            genres = genres,
            originalLanguage = genres.firstNotNullOfOrNull { comicTypeLanguage(it) },
            contentRating = if (genres.any { it in adultTags }) SManga.ContentRating.Adults else null,
            status = parseStatus(
                detailElement?.selectFirst(".book__detail-text:matchesOwn((?i)^\\s*Tình trạng:), .comic-status-detail, .comic-status")?.text()
                    ?: document.selectFirst(".comic-status-detail, .comic-status")?.text(),
            ),
            description = MarkdownDescription.Builder()
                .description(parseDescription(document))
                .build(),
            rating = rating,
            stats = SManga.Stats(
                views = viewRegex.find(document.selectFirst(".comic-review-inner")?.text().orEmpty())
                    ?.groupValues
                    ?.get(1)
                    ?.parseCount(),
                followers = document.select(".comic-follow-icon")
                    .firstOrNull { it.attr("title").isEmpty() }
                    ?.parent()
                    ?.selectFirst("strong")
                    ?.text()
                    ?.parseCount(),
            ),
            extraInfo = listOfNotNull(
                detailValue(document, "Chuyển ngữ")?.let { SManga.ExtraInfo("Nhóm dịch", it) },
                detailValue(document, "Tổng số chương")?.let { SManga.ExtraInfo("Tổng số chương", it) },
            ),
        )
    }

    private fun detailValue(document: Document, label: String): String? = document
        .select(".book__detail-text")
        .firstOrNull { it.selectFirst("span")?.text()?.trimEnd(':') == label }
        ?.text()
        ?.substringAfter(':', "")
        ?.takeIf { it.isNotEmpty() }

    private val viewRegex = Regex("""([0-9.,]+)\s*views""")
    private val adultTags = setOf("18+", "19+", "Adult", "Smut", "Hentai", "NSFW")

    private fun parseDescription(document: Document): String? {
        val introPaneId = document.selectFirst("a[role=tab][href^=#]:matchesOwn((?i)GIỚI THIỆU)")
            ?.attr("href")

        val introElement = introPaneId?.let { document.selectFirst(it) }
            ?: document.selectFirst("#intro-tab-content, #comic-intro, .tab-content .tab-pane.active.in, .tab-content .tab-pane.active")

        return introElement?.text()?.ifEmpty { null }
    }

    private fun parseStatus(statusText: String?): SManga.Status {
        val status = statusText?.lowercase() ?: return SManga.Status.UNKNOWN
        return when {
            "đang tiến hành" in status -> SManga.Status.ONGOING
            "hoàn thành" in status || "truyện full" in status -> SManga.Status.COMPLETED
            else -> SManga.Status.UNKNOWN
        }
    }

    // ============================== Chapters ==============================

    private fun parseChapterList(document: Document, scanlators: List<String>): List<SChapter> = extractChapterRows(document)
        .mapNotNull { chapterFromRow(it, scanlators) }
        .sortedByDescending { it.first }
        .map { it.second }
        .distinctBy { it.url }

    private fun extractChapterRows(document: Document): List<Element> = document
        .select("table.list-chapter tbody tr, table.list-chapter__container tbody tr, .chapter-list-inner tr, tr.sort-item")
        .ifEmpty { document.select("table tr") }

    private fun chapterFromRow(element: Element, scanlators: List<String>): Pair<Int, SChapter>? {
        val chapterNameElement = element.selectFirst("td.list-chapter__name a, td:first-child a") ?: return null

        val chapterLinkElement = element.selectFirst("a[href*=/chap], a[href*=/chuong], a[href*=/chapter]") ?: return null
        val chapterUrl = chapterLinkElement.absUrl("href")
        if (!chapterUrlRegex.containsMatchIn(chapterUrl)) return null

        val chapterName = chapterNameElement.ownText().ifEmpty { chapterNameElement.text() }

        val chapterOrder = element.attr("data-order").toIntOrNull()
            ?: chapterNumberRegex.find(chapterUrl)?.groupValues?.get(1)?.toIntOrNull()
            ?: 0

        val chapterDate = element.selectFirst("td.list-chapter__date, td:last-child")
            ?.text()
            ?.let(::parseDate)
            ?: 0L

        return chapterOrder to SChapter(
            url = chapterUrl.toHttpUrlOrNull()?.encodedPath ?: chapterUrl,
            name = chapterName,
            number = chapterNameNumberRegex.find(chapterName)?.groupValues?.get(1)?.toDoubleOrNull() ?: Double.NaN,
            scanlators = scanlators,
            dateUpload = chapterDate,
            stats = SChapter.Stats(
                views = element.selectFirst("td.list-chapter__view")?.text()?.parseCount(),
            ),
        )
    }

    private val chapterNameNumberRegex = Regex("""(?i)(?:chap|chương|chuong|chapter)\s*([0-9]+(?:\.[0-9]+)?)""")

    private fun parseDate(date: String): Long = dateFormat.tryParseDate(date, dateZone)

    // ============================== Pages =================================

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = getDocument("$baseUrl${chapter.url}")

        return document.select("#view-chapter img, #chapter-content img, .chapter-content img, .reading-content img, .content-chapter img, .box-chapter-content img")
            .map { it.absUrl("data-src").ifEmpty { it.absUrl("src") } }
            .filter { it.isNotBlank() && !it.startsWith("data:image") }
            .mapIndexed { index, imageUrl -> Page(index, imageUrl = imageUrl) }
    }

    // ============================== Helpers ===============================

    private fun extractImageUrl(element: Element?): String? {
        if (element == null) return null

        val imageUrl = element.absUrl("data-src")
            .ifEmpty { element.absUrl("src") }

        return imageUrl.ifEmpty { null }
    }

    private fun normalizeThumbnail(url: String?): String? {
        if (url == null) return null
        return url.replace(thumbnailSizeRegex, "")
    }

    // ============================== Filters ===============================

    override val supportsFilterFetching get() = true

    override suspend fun fetchFilterData(): JsonElement = client.get("$baseUrl/tim-kiem", Fetch.DOCUMENT).asJsoup()
        .select("select[name='genres[]'] option[value]")
        .mapNotNull { option ->
            val id = option.attr("value").takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val name = option.text().takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            GenreOption(name, id)
        }
        .distinctBy { it.id }
        .toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList = getFilters(data?.parseAs<List<GenreOption>>())

    private val mangaPathRegex = Regex("""/truyen-tranh/""")
    private val chapterUrlRegex = Regex("""/(?:chap|chuong|chapter)""", RegexOption.IGNORE_CASE)
    private val chapterNumberRegex = Regex("""/(?:chap|chuong|chapter)-([0-9]+)""", RegexOption.IGNORE_CASE)
    private val thumbnailSizeRegex = Regex("""-[0-9]+x[0-9]+(?=\.(?:jpe?g|png|webp)$)""")
    private val dateFormat = DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.ROOT)
    private val dateZone = ZoneId.of("Asia/Ho_Chi_Minh")
}
