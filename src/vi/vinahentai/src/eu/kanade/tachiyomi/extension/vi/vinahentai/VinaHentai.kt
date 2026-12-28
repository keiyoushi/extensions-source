package eu.kanade.tachiyomi.extension.vi.vinahentai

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
import keiyoushi.utils.parseAs
import keiyoushi.utils.parseCount
import keiyoushi.utils.textOrNull
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.tryParse
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Response
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.util.Calendar
import kotlin.time.Instant

@Source
abstract class VinaHentai : KeiSource() {

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = apply {
        rateLimit(3)
    }

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val url = "$baseUrl/danh-sach/".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())
            .addQueryParameter("sort", "views")
            .build()
        return responseMangaList(client.get(url, Fetch.DOCUMENT))
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val url = "$baseUrl/danh-sach/".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())
            .addQueryParameter("sort", "updatedAt")
            .build()
        return responseMangaList(client.get(url, Fetch.DOCUMENT))
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        if (query.isNotBlank()) {
            val url = "$baseUrl/search".toHttpUrl().newBuilder()
                .addQueryParameter("page", page.toString())
                .addQueryParameter("q", query)
                .build()
            return responseMangaSearch(client.get(url, Fetch.DOCUMENT))
        }

        var genreSlug: String? = null
        var sort = "updatedAt"
        var status = ""

        filters.forEach { filter ->
            when (filter) {
                is GenreFilter -> genreSlug = filter.selected
                is SortFilter -> sort = filter.toUriPart()
                is StatusFilter -> status = filter.toUriPart()
                else -> {}
            }
        }

        return if (genreSlug != null) {
            val url = "$baseUrl/genres/$genreSlug".toHttpUrl().newBuilder()
                .addQueryParameter("page", page.toString())
                .addQueryParameter("sort", sort)
                .apply { if (status.isNotEmpty()) addQueryParameter("status", status) }
                .build()
            responseMangaList(client.get(url, Fetch.DOCUMENT))
        } else {
            val url = "$baseUrl/danh-sach".toHttpUrl().newBuilder()
                .addQueryParameter("page", page.toString())
                .addQueryParameter("sort", sort)
                .apply { if (status.isNotEmpty()) addQueryParameter("status", status) }
                .build()
            responseMangaList(client.get(url, Fetch.DOCUMENT))
        }
    }

    private fun responseMangaList(response: Response): MangasPage {
        val mangas = response.asJsoup()
            .select(".grid a[href*=\"/truyen-hentai/\"]")
            .mapNotNull { mapMangaGrid(it) }
            .distinctBy { it.url }

        val hasNextPage = mangas.size >= MANGA_PER_PAGE

        return MangasPage(mangas, hasNextPage)
    }

    private fun mapMangaGrid(element: Element): SManga = SManga(
        url = element.absUrl("href").toStoredPath(),
        title = element.select("div[title]")
            .firstOrNull { it.attr("title").isNotBlank() }
            ?.attr("title")!!,
        thumbnailUrl = element.selectFirst("img")?.absUrl("src"),
    )

    private fun responseMangaSearch(response: Response): MangasPage {
        val document = response.asJsoup()

        val mangas = document
            .select("a.group[href^=\"/truyen-hentai/\"]")
            .mapNotNull { mapMangaSearch(it) }
            .distinctBy { it.url }

        val currentPage = PAGE_REGEX
            .find(document.location())?.groupValues?.get(1)?.toIntOrNull() ?: 1

        val maxPage = document.selectFirst("input[type=number][max]")
            ?.attr("max")
            ?.toIntOrNull() ?: 1

        val hasNextBtn = document.select("a[href*=\"page=${currentPage + 1}\"]").isNotEmpty() ||
            document.select("button[title*=\"${currentPage + 1}\"]").isNotEmpty()

        val hasNextPage = (currentPage < maxPage) || hasNextBtn

        return MangasPage(mangas, hasNextPage)
    }

    private fun mapMangaSearch(element: Element): SManga = SManga(
        url = element.absUrl("href").toStoredPath(),
        title = element.selectFirst("h2")!!.text(),
        thumbnailUrl = element.selectFirst("img")?.absUrl("src"),
    )

    private fun String.toStoredPath(): String = toHttpUrlOrNull()?.let { it.pathSegments.joinToString("/", prefix = "/") } ?: this

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null

        val detailUrl = if (url.pathSegments.firstOrNull() == "truyen-hentai") {
            url
        } else {
            val chapterDocument = client.get(url, Fetch.DOCUMENT).asJsoup()
            if (chapterDocument.selectFirst("a[aria-label=Đọc từ đầu]") == null) return null
            chapterDocument.selectFirst("a[href*=\"/truyen-hentai/\"]")
                ?.absUrl("href")
                ?.toHttpUrl()
                ?: return null
        }
        val slug = detailUrl.pathSegments.getOrNull(1)?.takeIf { it.isNotEmpty() } ?: return null
        val mangaUrl = "/truyen-hentai/$slug/"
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
            chapters = fetchChapters(document),
        )
    }

    private fun parseMangaDetails(document: Document, mangaUrl: String): SManga {
        val title = document.selectFirst("h1")!!.text()
        val genres = document.labelValue("Thể loại:")
            ?.select("a[href^='/genres/']")
            ?.map { it.text() }
            ?.filter { it.isNotEmpty() && !it.startsWith("+") }
            .orEmpty()

        return SManga(
            url = mangaUrl,
            title = title,
            altTitles = document.selectFirst("h1 + div")
                ?.textOrNull()
                ?.takeIf { it != title }
                ?.let(::listOf)
                .orEmpty(),
            thumbnailUrl = document.selectFirst("img[alt*=Bìa]")?.absUrl("src")
                ?: document.selectFirst("img[src*=story-images]")?.absUrl("src"),
            author = document.labelValue("Tác giả:")
                ?.select("a[href^='/authors/']")
                ?.mapNotNull { it.selectFirst("span.truncate")?.textOrNull() ?: it.textOrNull() }
                ?.filter { it.isNotEmpty() && !it.startsWith("+") }
                ?.joinToString()
                ?.ifEmpty { null },
            status = parseStatus(document.labelValue("Tình trạng:")?.text()),
            originalLanguage = genres.firstNotNullOfOrNull { comicTypeLanguage(it) },
            contentRating = SManga.ContentRating.Adults,
            description = MarkdownDescription.Builder()
                .description(
                    document.selectFirst("#manga-description-section .text-txt-secondary")
                        ?.wholeText()
                        ?.trim()
                        ?.takeIf { it.isNotEmpty() },
                )
                .build(),
            genres = genres,
            stats = SManga.Stats(
                views = document.selectFirst("span[title='Lượt xem']")?.text()?.parseCount(),
                likes = document.selectFirst("span[title='Tổng lượt thích']")?.text()?.parseCount(),
                followers = document.parseFollowers(),
            ),
            extraInfo = listOfNotNull(
                document.labelValue("Cập nhật:")?.selectFirst("time")?.attr("title")
                    ?.takeIf { it.isNotBlank() }
                    ?.let { SManga.ExtraInfo("Cập nhật", it) },
                document.selectFirst("span[title='Tổng số trang']")?.text()?.parseCount()
                    ?.let { SManga.ExtraInfo("Tổng số trang", it.toString()) },
                document.selectFirst("button[aria-label^='Copy mã truyện']")?.text()
                    ?.removePrefix("#")
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { SManga.ExtraInfo("Mã truyện", it) },
            ),
        )
    }

    private fun Document.labelValue(label: String): Element? = select("div.w-28")
        .firstOrNull { it.text() == label }
        ?.nextElementSibling()

    private fun parseStatus(status: String?): SManga.Status {
        val text = status?.lowercase().orEmpty()
        return when {
            "hoàn thành" in text -> SManga.Status.COMPLETED
            "tiến hành" in text -> SManga.Status.ONGOING
            "tạm ngưng" in text || "tạm dừng" in text -> SManga.Status.ON_HIATUS
            "hủy" in text || "huỷ" in text -> SManga.Status.CANCELLED
            else -> SManga.Status.UNKNOWN
        }
    }

    private fun Document.parseFollowers(): Long? = select("span")
        .firstOrNull { it.text().startsWith("Theo dõi (") }
        ?.text()
        ?.substringAfter('(')
        ?.substringBefore(')')
        ?.parseCount()

    private fun fetchChapters(document: Document): List<SChapter> = document.select("a.block[href^=/truyen-hentai/]")
        .filter { element ->
            val href = element.attr("href")
            href.count { it == '/' } > 2
        }
        .map { element ->
            val time = element.selectFirst("time")
            SChapter(
                url = element.absUrl("href").toStoredPath(),
                name = element.selectFirst("span")?.text() ?: element.text(),
                dateUpload = Instant.tryParse(time?.attr("datetime")).takeIf { it != 0L }
                    ?: parseRelativeDate(time?.text()),
                stats = SChapter.Stats(
                    views = element.selectFirst("span.text-txt-secondary")?.text()?.parseCount(),
                ),
            )
        }
        .distinctBy { it.url }

    private fun parseRelativeDate(dateStr: String?): Long {
        if (dateStr.isNullOrBlank()) return 0L

        val calendar = Calendar.getInstance()
        val number = NUMBER_REGEX.find(dateStr)?.value?.toIntOrNull() ?: return 0L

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

    // Don't anchor to a specific image subdomain (e.g. "cdn.") - the site has already
    // rotated it once (cdn.vinahentai.club -> vnht.vinahentai.blog), silently breaking
    // every page fetch since the regex then matched nothing. The "/manga-images/" path
    // segment is the actually stable part.
    private val imageUrlRegex = Regex("""https://[^"'\s\\]+/manga-images/[^"'\s\\]+""")

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val body = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).use { it.body.string() }

        val imageUrls = imageUrlRegex.findAll(body)
            .map { it.value }
            .distinct()
            .toList()

        if (imageUrls.isEmpty()) return emptyList()

        return imageUrls.mapIndexed { index, imageUrl ->
            Page(index, imageUrl = imageUrl)
        }
    }

    override val supportsFilterFetching get() = true

    override suspend fun fetchFilterData(): JsonElement {
        val document = client.get("$baseUrl/danh-sach", Fetch.DOCUMENT).asJsoup()

        return document.select("a[href*=/genres/]")
            .mapNotNull { element ->
                val slug = element.absUrl("href").toHttpUrlOrNull()?.pathSegments?.getOrNull(1).orEmpty()
                val name = element.text()

                if (slug.isNotEmpty() && name.isNotEmpty()) {
                    GenreOption(name = name, slug = slug)
                } else {
                    null
                }
            }
            .distinctBy { it.slug }
            .sortedBy { it.name.lowercase() }
            .toJsonElement()
    }

    override fun getFilterList(data: JsonElement?): FilterList {
        val genres = data?.parseAs<List<GenreOption>>().orEmpty()

        return FilterList(
            buildList {
                if (genres.isNotEmpty()) {
                    add(GenreFilter(genres))
                }
                add(SortFilter())
                add(StatusFilter())
            },
        )
    }

    companion object {
        private const val MANGA_PER_PAGE = 24

        private val NUMBER_REGEX = Regex("""\d+""")
        private val PAGE_REGEX = Regex("""page=(\d+)""")
    }
}
