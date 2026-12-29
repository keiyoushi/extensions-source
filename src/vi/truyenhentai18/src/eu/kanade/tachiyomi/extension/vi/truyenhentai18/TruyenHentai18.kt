package eu.kanade.tachiyomi.extension.vi.truyenhentai18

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
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Response
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@Source
abstract class TruyenHentai18 : KeiSource() {
    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = rateLimit(3)

    override suspend fun getPopularMangaList(page: Int): MangasPage = parseMangaPage(client.get(buildPagedUrl("/xem-nhieu-nhat", page), Fetch.DOCUMENT))

    private fun parseMangaPage(response: Response): MangasPage {
        val document = response.asJsoup()
        val mangas = document.select("div.col-6.col-md-4.col-lg-2.mb-3").map { element ->
            val link = element.selectFirst("a")!!
            SManga(
                url = link.absUrl("href").toStoredPath(),
                title = element.selectFirst("h2")!!.text(),
                thumbnailUrl = element.selectFirst("img")?.let(::imageUrl),
            )
        }

        return MangasPage(mangas, document.selectFirst("ul.pagination li a:contains(»)") != null)
    }

    private fun imageUrl(element: Element): String? = when {
        element.hasAttr("data-src") -> element.attr("abs:data-src")
        else -> element.attr("abs:src")
    }

    private fun buildPagedUrl(path: String, page: Int): String = if (page > 1) {
        "$baseUrl$path/page/$page"
    } else {
        "$baseUrl$path"
    }

    private fun String.toStoredPath(): String = toHttpUrlOrNull()?.let { it.pathSegments.joinToString("/", prefix = "/") } ?: this

    override suspend fun getLatestMangaList(page: Int): MangasPage = parseMangaPage(client.get(buildPagedUrl("/moi-cap-nhat", page), Fetch.DOCUMENT))

    override suspend fun getSearchMangaList(
        page: Int,
        query: String,
        filters: FilterList,
    ): MangasPage {
        val selectedGenre = filters.firstInstanceOrNull<GenreFilter>()?.toUriPart()
        val url = if (query.isBlank() && !selectedGenre.isNullOrEmpty()) {
            buildPagedUrl("/category/$selectedGenre", page).toHttpUrl()
        } else {
            buildPagedUrl("", page).toHttpUrl().newBuilder()
                .addQueryParameter("s", query)
                .build()
        }

        return parseMangaPage(client.get(url, Fetch.DOCUMENT))
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null

        val pathSegments = url.pathSegments
        val mangaPath = when {
            pathSegments.size == 1 && pathSegments[0].endsWith(".html") -> url.encodedPath
            pathSegments.size == 2 &&
                pathSegments[0].isNotEmpty() &&
                pathSegments[1].startsWith("chapter-") &&
                pathSegments[1].endsWith(".html") -> "/${pathSegments[0]}.html"
            else -> return null
        }

        val document = client.get("$baseUrl$mangaPath", Fetch.DOCUMENT).asJsoup()
        return parseMangaDetails(document, mangaPath).apply { initialized = true }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        return SMangaUpdate(
            manga = parseMangaDetails(document, manga.url, manga.memo),
            chapters = parseChapterList(document),
        )
    }

    private fun parseMangaDetails(
        document: Document,
        mangaUrl: String,
        memo: JsonObject = JsonObject(emptyMap()),
    ): SManga {
        val title = document.selectFirst("h1")!!.text()
        val genres = document.select("a.badge.bg-primary")
            .map(Element::text)
            .filter { it.isNotEmpty() }
            .distinct()
        val altTitles = document.selectFirst("h1.manga-title + p")?.text().orEmpty()
            .split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.equals(title, ignoreCase = true) }
            .distinct()
        val rating = ratingRegex.find(document.html())?.groupValues?.let { values ->
            val score = values[1].replace(',', '.').toDoubleOrNull()
            val votes = values[2].parseCount()
            if (score != null && score > 0 && (votes ?: 0) > 0) {
                SManga.Rating.of(score, 5, votes)
            } else {
                null
            }
        }
        var status = SManga.Status.UNKNOWN
        var author: String? = null
        document.select(".list-group-item, div").forEach { element ->
            val text = element.text()
            val normalizedText = text.lowercase()
            when {
                "trạng thái:" in normalizedText -> {
                    status = when {
                        "hoàn thành" in normalizedText -> SManga.Status.COMPLETED
                        "đang tiến hành" in normalizedText -> SManga.Status.ONGOING
                        else -> SManga.Status.UNKNOWN
                    }
                }
                "tác giả:" in normalizedText -> author = text.substringAfter(":").trim()
            }
        }
        val descriptionText = document.select(".description")
            .map { desc ->
                desc.clone().apply { select("h5, .section-title").remove() }
                    .wholeText()
                    .trim()
            }
            .filter { it.isNotEmpty() }
            .joinToString("\n")

        return SManga(
            url = mangaUrl,
            title = title,
            altTitles = altTitles,
            thumbnailUrl = document.selectFirst("img.manga-cover")?.absUrl("src")
                ?: document.selectFirst(".card img.img-fluid")?.absUrl("src"),
            author = author,
            status = status,
            originalLanguage = when (document.selectFirst("a[href*=/country/]")?.text()) {
                "Nhật Bản" -> "ja"
                "Hàn Quốc" -> "ko"
                "Trung Quốc" -> "zh"
                else -> null
            },
            contentRating = SManga.ContentRating.Adults,
            description = MarkdownDescription.Builder()
                .description(descriptionText)
                .build(),
            genres = genres,
            rating = rating,
            stats = SManga.Stats(
                views = document.select(".meta-item span:contains(Lượt xem:)")?.text()?.parseCount(),
                likes = document.select("em:contains(người đã yêu thích)")?.text()?.parseCount(),
            ),
            memo = memo,
        )
    }

    private fun parseChapterList(document: Document): List<SChapter> = document.select("div.chapter-item").map { element ->
        val link = element.selectFirst("a.fw-bold")!!
        val chapterName = link.text()
        val dateText = element.selectFirst("div.chapter-date")?.text()
        SChapter(
            url = link.absUrl("href").toStoredPath(),
            name = chapterName,
            dateUpload = parseRelativeDate(dateText),
            stats = SChapter.Stats(views = dateText?.substringBefore("•")?.parseCount()),
        )
    }

    private fun parseRelativeDate(value: String?): Long {
        val dateText = value?.substringAfterLast("•")?.trim()?.lowercase() ?: return 0L
        if ("trước" !in dateText) return 0L

        val amount = dateNumberRegex.find(dateText)?.value?.toIntOrNull() ?: return 0L
        val duration = when {
            "giây" in dateText -> amount.seconds
            "phút" in dateText -> amount.minutes
            "giờ" in dateText || "tiếng" in dateText -> amount.hours
            "ngày" in dateText -> amount.days
            "tuần" in dateText -> (amount * 7).days
            "tháng" in dateText -> (amount * 30).days
            "năm" in dateText -> (amount * 365).days
            else -> return 0L
        }

        return (Clock.System.now() - duration).toEpochMilliseconds()
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        .select("div#viewer.chapter-container img")
        .mapIndexed { index, element ->
            Page(index, imageUrl = imageUrl(element))
        }

    override val supportsFilterFetching get() = true

    override suspend fun fetchFilterData(): JsonElement {
        val categoryMenu = client.get(baseUrl, Fetch.DOCUMENT).asJsoup()
            .selectFirst("#categoryDropdown")
            ?.nextElementSibling()

        val genres = categoryMenu
            ?.select("a[href*=/category/]")
            .orEmpty()
            .mapNotNull { link ->
                val name = link.text().takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                val pathSegments = link.absUrl("href").toHttpUrlOrNull()?.pathSegments
                    ?: return@mapNotNull null
                val categoryIndex = pathSegments.indexOf("category")
                val slug = pathSegments.getOrNull(categoryIndex + 1)
                    ?.takeIf { it.isNotEmpty() }
                    ?: return@mapNotNull null
                GenreOption(name, slug)
            }
            .distinctBy { it.slug }

        return if (genres.isEmpty()) {
            genres.toJsonElement()
        } else {
            listOf(GenreOption("Tất cả", ""), *genres.toTypedArray()).toJsonElement()
        }
    }

    override fun getFilterList(data: JsonElement?): FilterList = getFilters(data?.parseAs<List<GenreOption>>())

    private val ratingRegex = Regex("""([0-9]+(?:[.,][0-9]+)?)\s*/\s*5\s*-\s*\(\s*([0-9.,]+)\s*bình chọn\)""")
    private val dateNumberRegex = Regex("""\d+""")
}
