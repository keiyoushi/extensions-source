package eu.kanade.tachiyomi.extension.vi.truyenhentaiz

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
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.parseCount
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.tryParseDate
import keiyoushi.utils.tryParseDateTime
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
abstract class TruyenHentaiz : KeiSource() {

    override fun OkHttpClient.Builder.configureClient() = rateLimit(3)

    override suspend fun getPopularMangaList(page: Int): MangasPage = parseMangaPage(client.get(buildPagedUrl("/xem-nhieu-nhat", page), Fetch.DOCUMENT))

    private fun buildPagedUrl(path: String, page: Int): String = if (page > 1) {
        "$baseUrl$path/page/$page"
    } else {
        "$baseUrl$path"
    }

    private fun parseMangaPage(response: Response): MangasPage {
        val currentPage = parseCurrentPage(response.request.url)
        val document = response.asJsoup()
        val mangas = document.select("section.container-box-manga .card.card-manga")
            .map(::mangaFromElement)
        val hasNextPage = document.selectFirst(".pagination a.page-link[data-page=${currentPage + 1}]") != null

        return MangasPage(mangas, hasNextPage)
    }

    private fun parseCurrentPage(url: HttpUrl): Int {
        val pageIndex = url.pathSegments.indexOf("page")
        return url.pathSegments.getOrNull(pageIndex + 1)?.toIntOrNull() ?: 1
    }

    private fun mangaFromElement(element: Element): SManga {
        val linkElement = element.selectFirst("div.card-manga-body > a[href]")!!
        return SManga(
            url = linkElement.absUrl("href").toStoredPath(),
            title = linkElement.selectFirst("h2.card-manga-title")!!.text(),
            thumbnailUrl = element.selectFirst("img.card-img-top")?.extractImageUrl(),
        )
    }

    private fun Element.extractImageUrl(): String? = absUrl("src")
        .ifEmpty { absUrl("data-src") }
        .ifEmpty { null }

    private fun String.toStoredPath(): String = toHttpUrlOrNull()?.let { it.pathSegments.joinToString("/", prefix = "/") } ?: this

    override suspend fun getLatestMangaList(page: Int): MangasPage = parseMangaPage(client.get(buildPagedUrl("/moi-cap-nhat", page), Fetch.DOCUMENT))

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = if (query.isNotBlank()) {
            baseUrl.toHttpUrl().newBuilder().apply {
                if (page > 1) {
                    addPathSegment("page")
                    addPathSegment(page.toString())
                }
                addQueryParameter("s", query)
            }.build()
        } else {
            val genreSlug = filters.firstInstanceOrNull<GenreFilter>()?.toUriPart()
                ?: return getPopularMangaList(page)
            buildPagedUrl("/category/$genreSlug", page).toHttpUrl()
        }

        return parseMangaPage(client.get(url, Fetch.DOCUMENT))
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null

        val detailPath = when {
            url.pathSegments.size == 1 && url.pathSegments[0].endsWith(".html") -> url.encodedPath
            url.pathSegments.size == 2 &&
                url.pathSegments[1].startsWith("chapter-") &&
                url.pathSegments[1].endsWith(".html") -> "/${url.encodedPathSegments[0]}.html"
            else -> return null
        }

        val document = client.get("$baseUrl$detailPath", Fetch.DOCUMENT).asJsoup()
        return parseMangaDetails(document, detailPath).apply { initialized = true }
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
            chapters = parseChapterList(document),
        )
    }

    private fun parseMangaDetails(document: Document, mangaUrl: String): SManga {
        val mangaInfo = document.selectFirst(".card.mb-3 .manga-info")
        val country = document.selectFirst("a[href*=/country/]")?.text()
        val rating = ratingRegex.find(document.html())?.groupValues?.let { values ->
            val score = values[1].replace(',', '.').toDoubleOrNull()
            val votes = values[2].parseCount()
            if (score != null && score > 0 && (votes ?: 0) > 0) {
                SManga.Rating.of(score, 5, votes)
            } else {
                null
            }
        }

        return SManga(
            url = mangaUrl,
            title = document.selectFirst(".card.mb-3 h3.card-title, .pagetitle h1")!!.text(),
            thumbnailUrl = document.selectFirst(".card.mb-3 img.single-thumbnail, .card.mb-3 img")?.extractImageUrl(),
            status = parseStatus(mangaInfo?.selectFirst("span:contains(Status:) strong")?.text()),
            originalLanguage = when (country) {
                "Nhật Bản" -> "ja"
                "Hàn Quốc" -> "ko"
                "Trung Quốc" -> "zh"
                else -> null
            },
            contentRating = SManga.ContentRating.Adults,
            description = MarkdownDescription.Builder()
                .description(document.selectFirst(".card.mb-3 p.desc")?.text()?.ifEmpty { null })
                .build(),
            genres = mangaInfo?.select(".categories a")
                ?.map { it.text() }
                ?.filter { it.isNotEmpty() }
                ?.distinct()
                .orEmpty(),
            rating = rating,
            stats = SManga.Stats(
                views = mangaInfo?.selectFirst("span:has(i.bi-eye) strong")?.text()?.parseCount(),
            ),
            extraInfo = listOfNotNull(
                country?.let { SManga.ExtraInfo("Quốc gia", it) },
            ),
        )
    }

    private fun parseStatus(statusText: String?): SManga.Status {
        val normalizedStatus = statusText?.lowercase()
        return when {
            normalizedStatus == null -> SManga.Status.UNKNOWN
            "đang tiến hành" in normalizedStatus || "đang cập nhật" in normalizedStatus || "ongoing" in normalizedStatus -> SManga.Status.ONGOING
            "hoàn thành" in normalizedStatus || "full" in normalizedStatus || "completed" in normalizedStatus -> SManga.Status.COMPLETED
            "tạm ngưng" in normalizedStatus || "tạm dừng" in normalizedStatus -> SManga.Status.ON_HIATUS
            else -> SManga.Status.UNKNOWN
        }
    }

    private fun parseChapterList(document: Document): List<SChapter> = document
        .select("div.card:has(h2.card-title:contains(Chapters)) li.list-group-item:has(a[href])")
        .ifEmpty { document.select("li.list-group-item:has(a[href*=/chapter-])") }
        .map { element ->
            val chapterLink = element.selectFirst("a[href]")!!
            val chapterName = chapterLink.selectFirst("span.fw-bold")?.text() ?: chapterLink.text()
            SChapter(
                url = chapterLink.absUrl("href").toStoredPath(),
                name = chapterName,
                dateUpload = parseChapterDate(element.selectFirst("em")?.text()),
                stats = SChapter.Stats(views = element.selectFirst("span.badge")?.text()?.parseCount()),
            )
        }

    private fun parseChapterDate(dateText: String?): Long {
        if (dateText.isNullOrBlank()) return 0L

        val normalizedDate = multipleSpacesRegex.replace(dateText, " ")
        val relativeDate = parseRelativeDate(normalizedDate.lowercase())
        if (relativeDate != 0L) return relativeDate

        val dateTime = chapterDateTimeFormat.tryParseDateTime(normalizedDate, vietnamZone)
        if (dateTime != 0L) return dateTime
        return chapterDateFormat.tryParseDate(normalizedDate, vietnamZone)
    }

    private fun parseRelativeDate(dateText: String): Long {
        if (dateText == "mới" || "vừa xong" in dateText) return Clock.System.now().toEpochMilliseconds()

        val amount = relativeDateNumberRegex.find(dateText)?.value?.toIntOrNull() ?: return 0L
        val duration = when {
            "giây" in dateText -> amount.seconds
            "phút" in dateText -> amount.minutes
            "giờ" in dateText -> amount.hours
            "ngày" in dateText -> amount.days
            "tuần" in dateText -> (amount * 7).days
            "tháng" in dateText -> (amount * 30).days
            "năm" in dateText -> (amount * 365).days
            else -> return 0L
        }

        return (Clock.System.now() - duration).toEpochMilliseconds()
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        val imageUrls = document.select("#chapter-content img[src], #chapter-content img[data-src]")
            .mapNotNull { it.extractImageUrl() }
            .filterNot { it.startsWith("data:") }
            .filterNot(::isChapterBanner)
            .ifEmpty {
                document.select("#chapter-content img, .chapter-content img")
                    .mapNotNull { it.extractImageUrl() }
                    .filterNot { it.startsWith("data:") }
                    .filterNot(::isChapterBanner)
            }
            .distinct()

        return imageUrls.mapIndexed { index, imageUrl ->
            Page(index, imageUrl = imageUrl)
        }
    }

    private fun isChapterBanner(imageUrl: String): Boolean = imageUrl.toHttpUrlOrNull()?.pathSegments?.lastOrNull() == "bn.png"

    override val supportsFilterFetching get() = true

    override suspend fun fetchFilterData(): JsonElement = client.get(baseUrl, Fetch.DOCUMENT).asJsoup()
        .select("#sidebar > ul.sidebar-nav > li.nav-item:has(> a:contains(Thể loại)) a[href*=/category/]")
        .mapNotNull { link ->
            val name = link.text().takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val slug = link.absUrl("href").toHttpUrlOrNull()?.pathSegments?.getOrNull(1)
                ?: return@mapNotNull null
            GenreOption(name, slug)
        }
        .distinctBy { it.slug }
        .toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList = getFilters(data?.parseAs<List<GenreOption>>())

    override val supportsRelatedMangas get() = true

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        val relatedContainer = document.select("h2.card-title")
            .firstOrNull { it.text().contains("Truyện liên quan") }
            ?.parent()
            ?: return emptyList()

        return relatedContainer.select(".card.card-manga")
            .map(::mangaFromElement)
            .distinctBy { it.url }
    }

    private val ratingRegex = Regex("""([0-9]+(?:[.,][0-9]+)?)\s*/\s*5\s*-\s*\(\s*([0-9.,]+)\s*bình chọn\)""")
    private val multipleSpacesRegex = Regex("""\s+""")
    private val relativeDateNumberRegex = Regex("""\d+""")
    private val chapterDateTimeFormat = DateTimeFormatter.ofPattern("HH:mm dd-MM-yyyy", Locale.ROOT)
    private val chapterDateFormat = DateTimeFormatter.ofPattern("dd-MM-yyyy", Locale.ROOT)
    private val vietnamZone = ZoneId.of("Asia/Ho_Chi_Minh")
}
