package eu.kanade.tachiyomi.extension.vi.meosua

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
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Response
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@Source
abstract class MeoSua : KeiSource() {

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = apply {
        rateLimit(3)
    }

    // ============================== Popular ===============================

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val url = "$baseUrl/xem-nhieu-nhat/".toHttpUrl().newBuilder()
            .addQueryParameter("trang", page.toString())
            .build()
        return parseMangaList(client.get(url, Fetch.DOCUMENT))
    }

    // ============================== Latest ================================

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val url = "$baseUrl/truyen-moi-cap-nhat/".toHttpUrl().newBuilder()
            .addQueryParameter("trang", page.toString())
            .build()
        return parseMangaList(client.get(url, Fetch.DOCUMENT))
    }

    // ============================== Search ================================

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        if (query.isNotBlank()) {
            val url = "$baseUrl/".toHttpUrl().newBuilder()
                .addQueryParameter("s", query)
                .build()
            return parseSearchManga(client.get(url, Fetch.DOCUMENT))
        }

        val genrePath = filters.firstInstanceOrNull<GenreFilter>()?.selectedPath()
        if (genrePath != null) {
            val url = "$baseUrl$genrePath".toHttpUrl().newBuilder()
                .addQueryParameter("trang", page.toString())
                .build()
            return parseMangaList(client.get(url, Fetch.DOCUMENT))
        }

        return getLatestMangaList(page)
    }

    private fun parseSearchManga(response: Response): MangasPage {
        val mangas = response.asJsoup()
            .select("article.uk-panel.uk-margin-small-bottom:has(h3 a[href*=\"/truyen/\"])")
            .map(::mangaFromElement)
            .distinctBy { it.url }

        return MangasPage(mangas, hasNextPage = false)
    }

    private fun parseMangaList(response: Response): MangasPage {
        val document = response.asJsoup()
        val mangas = document.select("article.uk-panel.uk-margin-small-bottom:has(h3 a[href*=\"/truyen/\"])")
            .map(::mangaFromElement)
            .distinctBy { it.url }
        val hasNextPage = document.selectFirst(".uk-pagination [uk-pagination-next]") != null
        return MangasPage(mangas, hasNextPage)
    }

    private fun mangaFromElement(element: Element): SManga {
        val titleLink = element.selectFirst("h3 a[href*=\"/truyen/\"]")!!
        val href = titleLink.absUrl("href")

        return SManga(
            url = href.toHttpUrlOrNull()?.encodedPath ?: href,
            title = titleLink.text(),
            thumbnailUrl = element.selectFirst("img")?.let(::imageUrlFromElement),
        )
    }

    // ============================== Details ===============================

    private fun parseMangaDetails(document: Document, url: String): SManga {
        val title = document.selectFirst(
            "h2#category-title, section#single-block h2, #single-block h2.uk-margin-remove-top, h2.uk-margin-remove-top",
        )!!.text()
        val genres = document.select(".tab-story a[href*=\"/the-loai/\"]")
            .map { it.text() }
            .filter { it.isNotEmpty() }
            .distinct()
        val infoBlock = document.select("div.uk-margin-small-top")
            .firstOrNull { it.text().contains("Tên khác") || it.selectFirst("a[href*=/nhom/]") != null }
        val infoText = infoBlock?.text().orEmpty()
        val altTitles = altTitleRegex.find(infoText)?.groupValues?.get(1)
            ?.split(',', '|')
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() && !it.equals(title, ignoreCase = true) }
            ?.distinct()
            .orEmpty()
        val scanlators = infoBlock?.select("a[href*=/nhom/]")
            ?.mapNotNull { it.text().takeIf(String::isNotEmpty) }
            ?.distinct()
            .orEmpty()
        val metaText = document.selectFirst(".uk-text-secondary")?.text().orEmpty()
        val chapterCount = chapterCountRegex.find(metaText)?.groupValues?.get(1)
        val voteText = document.selectFirst("#vote-desc")?.text().orEmpty()
        val rating = voteRegex.find(voteText)?.groupValues?.let { values ->
            val score = values[1].replace(',', '.').toDoubleOrNull()
            val votes = values[2].replace(".", "").toIntOrNull()
            if (score != null && score > 0 && (votes ?: 0) > 0) {
                SManga.Rating.of(score, 5, votes)
            } else {
                null
            }
        }
        val status = document.selectFirst(".tab-story [uk-icon=\"icon: file-edit\"]")
            ?.parent()
            ?.text()
            ?.let(::parseStatus)
            ?: SManga.Status.UNKNOWN

        return SManga(
            url = url,
            title = title,
            altTitles = altTitles,
            thumbnailUrl = document.selectFirst(".single-thumb img")?.absUrl("src"),
            genres = genres,
            originalLanguage = genres.firstNotNullOfOrNull { comicTypeLanguage(it) },
            contentRating = if (genres.any { it in adultGenres }) SManga.ContentRating.Adults else null,
            status = status,
            description = MarkdownDescription.Builder()
                .description(
                    document.selectFirst(".tab-story .hide-long-text p")
                        ?.text()
                        ?.ifEmpty {
                            document.selectFirst(".tab-story h3:contains(Tóm tắt) + p")
                                ?.text()
                        },
                )
                .build(),
            rating = rating,
            stats = SManga.Stats(views = parseCompactNumber(metaText)),
            extraInfo = listOfNotNull(
                scanlators.takeIf { it.isNotEmpty() }?.let { SManga.ExtraInfo("Nhóm dịch", it) },
                chapterCount?.let { SManga.ExtraInfo("Số chương", it) },
            ),
        )
    }

    private fun parseCompactNumber(text: String): Long? {
        val match = compactNumberRegex.find(text) ?: return null
        val value = match.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
        val multiplier = when (match.groupValues[2].uppercase()) {
            "N", "K" -> 1_000.0
            "M" -> 1_000_000.0
            "B" -> 1_000_000_000.0
            else -> 1.0
        }
        return (value * multiplier).toLong()
    }

    private val compactNumberRegex = Regex("""([0-9]+(?:[.,][0-9]+)?)\s*(N|K|M|B)\b""")
    private val chapterCountRegex = Regex("""([0-9.,]+)\s*Chương""", RegexOption.IGNORE_CASE)
    private val voteRegex = Regex("""([0-9]+(?:[.,][0-9]+)?)\s*\(\s*([0-9.,]+)\s*đánh giá\)""")
    private val altTitleRegex = Regex("""Tên khác:\s*(.*?)\s*(?:Nhóm dịch:|$)""")
    private val adultGenres = setOf("18+", "Adult", "Smut", "Hentai", "NSFW")

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null

        val detailUrl = if (url.pathSegments.firstOrNull() == "truyen") {
            url
        } else {
            val chapterDocument = client.get(url, Fetch.DOCUMENT).asJsoup()
            if (chapterDocument.selectFirst("#view-chapter") == null) return null
            chapterDocument.selectFirst("a[href*=\"/truyen/\"]")
                ?.absUrl("href")
                ?.toHttpUrl()
                ?: return null
        }
        val slug = detailUrl.pathSegments.getOrNull(1)?.takeIf { it.isNotEmpty() } ?: return null
        val mangaUrl = "/truyen/$slug/"
        val document = client.get("$baseUrl$mangaUrl", Fetch.DOCUMENT).asJsoup()
        return parseMangaDetails(document, mangaUrl).apply { initialized = true }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()

        return SMangaUpdate(
            manga = parseMangaDetails(document, manga.url),
            chapters = { if (fetchChapters) fetchChapters(manga, document) else chapters },
        )
    }

    private suspend fun fetchChapters(manga: SManga, initialDocument: Document): List<SChapter> {
        val allChapters = mutableListOf<SChapter>()

        allChapters += initialDocument
            .select("#chapter-list-tab .chapter-item, .tab-story .chapter-list .chapter-item")
            .mapNotNull(::chapterFromElement)

        val maxPage = initialDocument.select("#chapter-list-tab .uk-pagination a[href*=\"?trang=\"]")
            .mapNotNull {
                chapterPageRegex.find(it.absUrl("href"))
                    ?.groupValues
                    ?.get(1)
                    ?.toIntOrNull()
            }
            .maxOrNull()
            ?: 1

        for (page in 2..maxPage) {
            val pageUrl = getMangaUrl(manga).toHttpUrl().newBuilder()
                .setQueryParameter("trang", page.toString())
                .build()
            val pageDocument = client.get(pageUrl, Fetch.DOCUMENT).asJsoup()
            allChapters += pageDocument
                .select("#chapter-list-tab .chapter-item, .tab-story .chapter-list .chapter-item")
                .mapNotNull(::chapterFromElement)
        }

        return allChapters.distinctBy { it.url }
    }

    private fun chapterFromElement(element: Element): SChapter? {
        val linkElement = element.selectFirst("a.uk-link-toggle") ?: return null
        val chapterUrl = linkElement.absUrl("href")
        if (chapterUrl.isBlank()) return null

        val chapterNameRaw = linkElement.selectFirst("h4")?.text() ?: return null
        val chapterName = chapterNameRegex.find(chapterNameRaw)
            ?.value
            ?.replace(chapterWordRegex, "Chap")
            ?.replace(multiSpaceRegex, " ")
            ?: chapterNameRaw

        val isLocked = element.selectFirst("[uk-icon=\"icon: lock\"], .uk-text-danger[uk-icon]") != null
        val chapterDate = element.selectFirst(".uk-article-meta [uk-icon=\"icon: calendar\"] + span")?.text()

        return SChapter(
            url = chapterUrl.toHttpUrlOrNull()?.encodedPath ?: chapterUrl,
            name = chapterName,
            dateUpload = parseDate(chapterDate),
            contentAccess = if (isLocked) SChapter.ContentAccess.Locked else SChapter.ContentAccess.Open,
        )
    }

    private fun parseDate(dateStr: String?): Long {
        val text = dateStr?.lowercase(Locale.ROOT) ?: return 0L

        relativeDateRegex.find(text)?.let { match ->
            val amount = match.groupValues[1].toLongOrNull() ?: return@let
            val elapsed = when (match.groupValues[2]) {
                "giây" -> amount.seconds
                "phút" -> amount.minutes
                "giờ" -> amount.hours
                "ngày" -> amount.days
                "tuần" -> (amount * 7).days
                "tháng" -> (amount * 30).days
                "năm" -> (amount * 365).days
                else -> return@let
            }
            return (Clock.System.now() - elapsed).toEpochMilliseconds()
        }

        return dateFormat.tryParseDate(dateStr, dateZone)
    }

    private fun parseStatus(statusText: String): SManga.Status {
        val normalizedStatus = statusText.lowercase()
        return when {
            "trọn bộ" in normalizedStatus -> SManga.Status.COMPLETED
            "đang tiến hành" in normalizedStatus -> SManga.Status.ONGOING
            else -> SManga.Status.UNKNOWN
        }
    }

    // ============================== Pages =================================

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()

        if (document.selectFirst("#view-chapter .lock-card, #view-chapter #unlock-chapter, #view-chapter #xu-lock") != null) {
            throw Exception(lockedChapterMessage)
        }

        val imageUrls = document.select("#view-chapter .chapter-content img")
            .ifEmpty { document.select(".chapter-content img, .view-comic img") }
            .mapNotNull(::imageUrlFromElement)
            .filterNot { placeholderImageRegex.containsMatchIn(it) }

        if (imageUrls.isEmpty()) return emptyList()

        return imageUrls.mapIndexed { index, imageUrl ->
            Page(index, imageUrl = imageUrl)
        }
    }

    private fun imageUrlFromElement(element: Element): String? = element.absUrl("data-src")
        .ifEmpty { element.absUrl("data-lazy-src") }
        .ifEmpty { element.absUrl("src") }
        .ifEmpty { null }

    // ============================== Filters ===============================

    override val supportsFilterFetching get() = true

    override suspend fun fetchFilterData(): JsonElement = client.get("$baseUrl/the-loai/", Fetch.DOCUMENT).asJsoup()
        .select("a.uk-button[href*=\"/the-loai/\"]:not(.uk-disabled)")
        .map { link ->
            GenreOption(
                name = link.text(),
                path = link.absUrl("href").toHttpUrl().encodedPath,
            )
        }
        .distinctBy { it.path }
        .sortedBy { it.name }
        .toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList {
        val genres = data?.parseAs<List<GenreOption>>().orEmpty()
        return FilterList(buildList { if (genres.isNotEmpty()) add(GenreFilter(genres)) })
    }

    // =============================== Related ==============================

    override val supportsRelatedMangas get() = true

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        val relatedSlider = document.select("h3")
            .firstOrNull { it.text().equals("Truyện khác của nhóm", ignoreCase = true) }
            ?.nextElementSibling()
            ?: return emptyList()

        return relatedSlider.select("a.uk-link-toggle[href*=\"/truyen/\"]").mapNotNull { link ->
            val title = link.selectFirst("h3")?.text()
                ?: link.selectFirst("img[alt]")?.attr("alt")?.removePrefix("Ảnh truyện ")
                ?: return@mapNotNull null

            val href = link.absUrl("href")
            SManga(
                url = href.toHttpUrlOrNull()?.encodedPath ?: href,
                title = title,
                thumbnailUrl = link.selectFirst("img")?.let(::imageUrlFromElement),
            )
        }.distinctBy { it.url }
    }

    private val lockedChapterMessage =
        "Vui lòng đăng nhập vào tài khoản phù hợp bằng webview để xem chương này"

    private val chapterNameRegex = Regex("""chap\s*\d+(?:\.\d+)?""", RegexOption.IGNORE_CASE)
    private val chapterWordRegex = Regex("""chap""", RegexOption.IGNORE_CASE)
    private val chapterPageRegex = Regex("""[?&]trang=(\d+)""")
    private val multiSpaceRegex = Regex("""\s+""")
    private val placeholderImageRegex = Regex("""/wp-content/uploads/\d{4}/\d{2}/(?:0|999)\.webp$""", RegexOption.IGNORE_CASE)
    private val dateFormat = DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.ROOT)
    private val dateZone = ZoneId.of("Asia/Ho_Chi_Minh")
    private val relativeDateRegex = Regex("""(\d+)\s*(giây|phút|giờ|ngày|tuần|tháng|năm)""")
}
