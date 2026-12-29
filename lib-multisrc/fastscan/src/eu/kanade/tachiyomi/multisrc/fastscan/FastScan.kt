package eu.kanade.tachiyomi.multisrc.fastscan

import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.network.Fetch
import keiyoushi.network.get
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
import keiyoushi.utils.textOrNull
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

abstract class FastScan : KeiSource() {

    override suspend fun getPopularMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList(SortFilter().apply { state = 4 }))

    override suspend fun getLatestMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList(SortFilter().apply { state = 0 }))

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = baseUrl.toHttpUrl().newBuilder().apply {
            if (query.isNotBlank()) {
                addPathSegment("tim-kiem")
                addQueryParameter("q", query)
            } else {
                addPathSegment("tim-kiem-nang-cao")

                addQueryParameter("category", filters.firstInstanceOrNull<GenreFilter>()?.selected ?: "")
                addQueryParameter("notcategory", "")
                addQueryParameter("status", filters.firstInstanceOrNull<StatusFilter>()?.value ?: "0")
                addQueryParameter("minchapter", filters.firstInstanceOrNull<MinChapterFilter>()?.value ?: "0")
                addQueryParameter("sort", filters.firstInstanceOrNull<SortFilter>()?.value ?: "0")
            }
            addQueryParameter("page", page.toString())
        }.build()

        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        return MangasPage(
            mangas = document.select("ul.list_grid.grid > li").map { it.toSManga() },
            hasNextPage = document.selectFirst(".page_redirect a:contains(›)") != null,
        )
    }

    protected fun Element.toSManga(): SManga {
        val link = selectFirst(".book_name a")!!
        return SManga(
            url = link.absUrl("href").toHttpUrl().encodedPath,
            title = link.text(),
            thumbnailUrl = selectFirst("img")?.imageUrl(),
        )
    }

    private fun Element.imageUrl() = absUrl("data-src").ifEmpty { absUrl("src") }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null

        val paths = if (url.pathSegments.size == 1) {
            listOf(url.encodedPath)
        } else {
            // A chapter doesn't always have the slug of its series, but its breadcrumb does
            client.get(url, Fetch.DOCUMENT).asJsoup().select(".breadcrumb a").mapNotNull { it.absUrl("href").toHttpUrlOrNull()?.encodedPath }
        }
        val path = paths.firstOrNull { SERIES_PATH_REGEX.matches(it) } ?: return null
        return getMangaUpdate(SManga(url = path, title = ""), emptyList(), fetchDetails = true, fetchChapters = false).manga()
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

    private fun parseMangaDetails(document: Document, url: String): SManga {
        val genres = document.select(".book_other ul.list01 a").map { it.text() }
        return SManga(
            url = url,
            title = document.selectFirst(".book_detail .book_other h1")!!.text(),
            thumbnailUrl = document.selectFirst(".book_info .book_avatar img")?.imageUrl(),
            author = document.info("Tác giả")?.takeUnless { it == "Đang cập nhật" },
            status = when (document.selectFirst("li.status p.col-xs-9")?.text()?.lowercase()) {
                "đang cập nhật" -> SManga.Status.ONGOING
                "hoàn thành" -> SManga.Status.COMPLETED
                else -> SManga.Status.UNKNOWN
            },
            originalLanguage = genres.firstNotNullOfOrNull(::comicTypeLanguage),
            contentRating = if ("Adult" in genres) SManga.ContentRating.Adults else null,
            description = MarkdownDescription.Builder()
                // The site praises itself in place of a missing synopsis
                .description(document.selectFirst(".story-detail-info:not(:contains(là website đọc truyện tranh))"))
                .build(),
            genres = genres,
            stats = SManga.Stats(
                views = document.info("Lượt xem")?.parseCount(),
                likes = document.info("Lượt thích")?.parseCount(),
                followers = document.info("Lượt theo dõi")?.parseCount(),
            ),
        )
    }

    private fun Document.info(label: String) = selectFirst("p:contains($label) + p")?.textOrNull()

    private fun parseChapterList(document: Document): List<SChapter> = document.select(".list_chapter .works-chapter-item").map { element ->
        val link = element.selectFirst(".name-chap a")!!
        SChapter(
            url = link.absUrl("href").toHttpUrl().encodedPath,
            name = link.text(),
            dateUpload = DATE_FORMAT.tryParseDate(element.selectFirst(".time-chap")?.text(), DATE_ZONE),
        )
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        .select("#chapter_content img, .page-chapter img, img.lozad")
        .map { it.imageUrl() }
        .filterNot { it.isEmpty() || it.startsWith("data:") }
        .distinct()
        .mapIndexed { index, imageUrl -> Page(index, imageUrl = imageUrl) }

    override val supportsFilterFetching get() = true

    override suspend fun fetchFilterData(): JsonElement = client.get(baseUrl, Fetch.DOCUMENT).asJsoup()
        // The menu has the genres in the order of their ids
        .select("a[href*=/the-loai/]")
        .mapIndexedNotNull { index, element -> element.textOrNull()?.let { GenreOption((index + 1).toString(), it) } }
        .distinctBy { it.name }
        .toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList = getFilters(data?.parseAs<List<GenreOption>>())

    companion object {
        private val DATE_FORMAT = DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.ROOT)
        private val DATE_ZONE = ZoneId.of("Asia/Ho_Chi_Minh")
        private val SERIES_PATH_REGEX = Regex("/[^/]+")
    }
}
