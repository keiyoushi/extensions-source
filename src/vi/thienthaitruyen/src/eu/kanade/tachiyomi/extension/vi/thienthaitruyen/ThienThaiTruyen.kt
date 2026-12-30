package eu.kanade.tachiyomi.extension.vi.thienthaitruyen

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
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Calendar
import java.util.Locale

@Source
abstract class ThienThaiTruyen : KeiSource() {
    override fun OkHttpClient.Builder.configureClient() = rateLimit(5)

    override suspend fun getPopularMangaList(page: Int): MangasPage = getMangaList(
        page = page,
        query = "",
        filters = FilterList(StatusFilter(), SortFilter().apply { state = 1 }),
    )

    private suspend fun getMangaList(
        page: Int,
        query: String,
        filters: FilterList,
    ): MangasPage {
        val url = "$baseUrl/tim-kiem-nang-cao".toHttpUrl().newBuilder().apply {
            if (query.isNotBlank()) {
                addQueryParameter("name", query)
            } else {
                filters.firstInstanceOrNull<GenreFilter>()?.state
                    ?.filter(Genre::state)
                    ?.forEach { addQueryParameter("genres", it.value) }
                addQueryParameter("status", filters.firstInstanceOrNull<StatusFilter>()?.selected ?: "all")
                addQueryParameter("sort", filters.firstInstanceOrNull<SortFilter>()?.selected ?: "latest")
            }
            addQueryParameter("page", page.toString())
        }.build()

        return parseMangaListPage(client.get(url, Fetch.DOCUMENT).asJsoup())
    }

    private fun parseMangaListPage(document: Document): MangasPage {
        val mangaElements = document.selectFirst("form#filters-container")
            ?.parent()
            ?.nextElementSibling()
            ?.select("a[href*=/truyen-tranh/]")
            ?.filter { it.selectFirst("span.line-clamp-2") != null }
            .orEmpty()

        val mangas = mangaElements
            .ifEmpty {
                document.select("a[href*=/truyen-tranh/]")
                    .filter { it.selectFirst("span.line-clamp-2") != null && it.selectFirst("img[src]") != null }
            }
            .map(::mangaFromElement)

        val hasNextPage = document.select("a[href*=page=]")
            .any { it.text().contains("Sau") }

        return MangasPage(mangas, hasNextPage)
    }

    private fun mangaFromElement(element: Element): SManga = SManga(
        url = element.absUrl("href").toStoredPath(),
        title = element.selectFirst("span.line-clamp-2")!!.text(),
        thumbnailUrl = element.selectFirst("img[src]")?.absUrl("src"),
    )

    private fun String.toStoredPath(): String = toHttpUrlOrNull()?.let { it.pathSegments.joinToString("/", prefix = "/") } ?: this

    override suspend fun getLatestMangaList(page: Int): MangasPage = getMangaList(
        page = page,
        query = "",
        filters = FilterList(StatusFilter(), SortFilter()),
    )

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage = getMangaList(page, query, filters)

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments.firstOrNull() != "truyen-tranh") return null

        val slug = url.pathSegments.getOrNull(1) ?: return null
        val mangaUrl = "/truyen-tranh/$slug"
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
            chapters = parseChapterList(document, scanlatorsFrom(document)),
        )
    }

    private fun parseMangaDetails(document: Document, mangaUrl: String): SManga {
        val genres = document.select("h3:containsOwn(Thể loại) + div a[href*=/the-loai/]")
            .map(Element::text)
            .distinct()
        val score = document.select("p.text-sm.text-white")
            .mapNotNull { ratingRegex.find(it.text())?.groupValues?.get(1)?.replace(',', '.')?.toDoubleOrNull() }
            .firstOrNull { it > 0 && it <= 10 }

        return SManga(
            url = mangaUrl,
            title = document.selectFirst("h1")!!.text(),
            thumbnailUrl = document.selectFirst("img[alt=poster]")?.absUrl("src"),
            author = document.infoValue("Tác giả"),
            status = parseStatus(document.infoValue("Trạng thái")),
            originalLanguage = comicTypeLanguage(document.infoValue("Loại")) ?: genres.firstNotNullOfOrNull { comicTypeLanguage(it) },
            contentRating = SManga.ContentRating.Adults,
            description = MarkdownDescription.Builder()
                .description(document.selectFirst("p.comic-content.desk, p.comic-content.mobile, p.comic-content")?.text())
                .build(),
            genres = genres,
            rating = score?.let { SManga.Rating.of(it, 10) },
            stats = SManga.Stats(
                views = document.infoValue("Lượt xem")?.parseCount(),
                followers = document.select("p")
                    .firstOrNull { it.text().startsWith("Theo dõi bởi") }
                    ?.text()
                    ?.parseCount(),
            ),
            extraInfo = listOfNotNull(
                document.infoValue("Nhóm dịch")?.takeIf { it.isNotBlank() }?.let { SManga.ExtraInfo("Nhóm dịch", it) },
                document.infoValue("Ngày cập nhật")?.takeIf { it.isNotBlank() }?.let { SManga.ExtraInfo("Ngày cập nhật", it) },
            ),
        )
    }

    private fun scanlatorsFrom(document: Document): List<String> = document.infoValue("Nhóm dịch")
        ?.split(",")
        ?.map { it.trim() }
        ?.filter { it.isNotEmpty() }
        .orEmpty()
        .distinct()

    private fun Document.infoValue(label: String): String? = select("p, h3")
        .firstOrNull { it.text() == label && it.parents().none { parent -> parent.tagName() == "a" } }
        ?.nextElementSibling()
        ?.text()

    private fun parseStatus(status: String?): SManga.Status {
        val normalizedStatus = status?.lowercase() ?: return SManga.Status.UNKNOWN
        return when {
            "đang ra" in normalizedStatus -> SManga.Status.ONGOING
            "hoàn thành" in normalizedStatus -> SManga.Status.COMPLETED
            else -> SManga.Status.UNKNOWN
        }
    }

    private fun parseChapterList(document: Document, scanlators: List<String> = emptyList()): List<SChapter> = document.select("div.chapter-items > a.flex.justify-between.items-center.w-full")
        .mapNotNull { element ->
            val url = element.absUrl("href").takeIf(String::isNotEmpty)
                ?: return@mapNotNull null
            val name = element.selectFirst("p.text-sm.text-white.font-medium")
                ?.text()
                ?.takeIf(String::isNotEmpty)
                ?: element.text().takeIf(String::isNotEmpty)
                ?: return@mapNotNull null

            SChapter(
                url = url.toStoredPath(),
                name = name,
                scanlators = scanlators,
                dateUpload = parseChapterDate(element.selectFirst("p.text-xs span")?.text()),
            )
        }

    private fun parseChapterDate(dateStr: String?): Long {
        val relativeDate = parseRelativeDate(dateStr)
        if (relativeDate != 0L) return relativeDate
        return dateFormat.tryParseDate(dateStr, dateZone)
    }

    private fun parseRelativeDate(dateStr: String?): Long {
        if (dateStr.isNullOrBlank()) return 0L

        val calendar = Calendar.getInstance()
        val number = numberRegex.find(dateStr)?.value?.toIntOrNull() ?: return 0L

        when {
            dateStr.contains("giây") -> calendar.add(Calendar.SECOND, -number)
            dateStr.contains("phút") -> calendar.add(Calendar.MINUTE, -number)
            dateStr.contains("giờ") -> calendar.add(Calendar.HOUR_OF_DAY, -number)
            dateStr.contains("ngày") -> calendar.add(Calendar.DAY_OF_MONTH, -number)
            dateStr.contains("tuần") -> calendar.add(Calendar.WEEK_OF_YEAR, -number)
            dateStr.contains("tháng") -> calendar.add(Calendar.MONTH, -number)
            dateStr.contains("năm") -> calendar.add(Calendar.YEAR, -number)
            else -> return 0L
        }

        return calendar.timeInMillis
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()

        val imageUrls = document
            .select("div.w-full.mx-auto.center img:not([title=banner])")
            .ifEmpty { document.select("div.center img:not([title=banner])") }
            .mapNotNull { image ->
                image.absUrl("src")
                    .takeIf(String::isNotBlank)
                    ?.takeUnless { it.contains("/banner/") }
            }

        return imageUrls.mapIndexed { index, imageUrl ->
            Page(index, imageUrl = imageUrl)
        }
    }

    override val supportsFilterFetching get() = true

    override suspend fun fetchFilterData(): JsonElement = client.get("$baseUrl/tim-kiem-nang-cao", Fetch.DOCUMENT).asJsoup()
        .select("#genres-filter input[name='genres[]'][value]")
        .mapNotNull { input ->
            val name = input.parent()?.text()?.takeIf(String::isNotEmpty) ?: return@mapNotNull null
            GenreOption(name, input.attr("value"))
        }
        .distinctBy { it.value }
        .toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList = getFilters(data?.parseAs<List<GenreOption>>())

    override val supportsRelatedMangas get() = true

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        val relatedContainer = document.select("h2")
            .firstOrNull { it.text() == "Liên quan" }
            ?.parent()
            ?.nextElementSibling()
            ?: return emptyList()

        return relatedContainer.children().mapNotNull { card ->
            val link = card.selectFirst("a[href*=/truyen-tranh/]") ?: return@mapNotNull null
            val title = link.attr("title").ifEmpty {
                card.selectFirst("h3")?.text().orEmpty()
            }.takeIf(String::isNotEmpty) ?: return@mapNotNull null

            SManga(
                url = link.absUrl("href").toStoredPath(),
                title = title,
                thumbnailUrl = card.selectFirst("img[src]")?.absUrl("src"),
            )
        }.distinctBy { it.url }
    }

    private val dateFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.ROOT)
    private val dateZone = ZoneId.of("Asia/Ho_Chi_Minh")
    private val ratingRegex = Regex("""([0-9]+(?:[.,][0-9]+)?)\s*/\s*10""")
    private val numberRegex = Regex("""\d+""")
}
