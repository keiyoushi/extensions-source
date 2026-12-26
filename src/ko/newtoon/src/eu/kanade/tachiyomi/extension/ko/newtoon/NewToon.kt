package eu.kanade.tachiyomi.extension.ko.newtoon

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
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.util.concurrent.ConcurrentHashMap

@Source
abstract class NewToon : KeiSource() {

    // The domain number changes; the live one redirects to its successor when it does.
    override suspend fun fetchBaseUrls(client: OkHttpClient): List<String> = listOf(
        client.get(baseUrl, Fetch.DOCUMENT).use { it.request.url.toString() },
    )

    override suspend fun getPopularMangaList(page: Int): MangasPage = listingPage(page, sort = "popular")

    override suspend fun getLatestMangaList(page: Int): MangasPage = listingPage(page, sort = "latest")

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val q = query.trim()
        return listingPage(
            page,
            mode = if (q.isNotBlank()) "search" else filters.firstInstanceOrNull<StatusFilter>()?.value ?: "ongoing",
            sort = filters.firstInstanceOrNull<SortFilter>()?.value ?: "latest",
            day = filters.firstInstanceOrNull<DayFilter>()?.value ?: "all",
            genre = filters.firstInstanceOrNull<GenreFilter>()?.value ?: "all",
            company = filters.firstInstanceOrNull<CompanyFilter>()?.value ?: "all",
            query = q,
        )
    }

    // The listing api pages by an opaque cursor the previous response hands back, not by number.
    // Keyed by list and page so another list paging at the same time (global search, migration) cannot
    // clobber the next page; concurrent because popular, latest and search can all run together.
    private val pageCursors = ConcurrentHashMap<String, String>()

    private suspend fun listingPage(
        page: Int,
        mode: String = "ongoing",
        sort: String = "latest",
        day: String = "all",
        genre: String = "all",
        company: String = "all",
        query: String = "",
    ): MangasPage {
        val signature = listOf(mode, sort, day, genre, company, query).joinToString("|")
        val cursor = if (page == 1) null else pageCursors["$signature|$page"]
        if (page > 1 && cursor == null) return MangasPage(emptyList(), hasNextPage = false)

        val url = "$baseUrl/api/webtoons".toHttpUrl().newBuilder()
            .addQueryParameter("mode", mode)
            .addQueryParameter("q", query)
            .addQueryParameter("day", day)
            .addQueryParameter("genre", genre)
            .addQueryParameter("company", company)
            .addQueryParameter("sort", sort)
            .apply { cursor?.let { addQueryParameter("cursor", it) } }
            .build()

        val response = client.get(url, Fetch.XHR).parseAs<WebtoonsResponse>()
        val next = response.next?.takeIf { it.isNotBlank() }
        if (next != null) pageCursors["$signature|${page + 1}"] = next
        val mangas = Jsoup.parseBodyFragment(response.html, baseUrl).select("article.webtoon-card").map { it.toSManga() }
        return MangasPage(mangas, hasNextPage = next != null)
    }

    private fun Element.toSManga() = SManga(
        url = selectFirst("a[data-webtoon-link]")!!.absUrl("href").substringAfter("/webtoon/").trimEnd('/'),
        title = selectFirst("h2")!!.text(),
        thumbnailUrl = selectFirst("img.webtoon-thumb")?.absUrl("src"),
        contentRating = SManga.ContentRating.Adults.takeIf { selectFirst(".card-meta")?.text()?.contains(ADULT) == true },
        readingMode = SManga.ReadingMode.LongStrip,
    )

    override fun getFilterList(data: JsonElement?): FilterList = getFilters()

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/webtoon/${manga.url}"

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (!NEWTOON_HOST.matches(url.host)) return null
        val segments = url.pathSegments
        val id = segments.getOrNull(segments.indexOf("webtoon") + 1)?.takeIf { it.toIntOrNull() != null } ?: return null
        return getMangaUpdate(SManga(url = id, title = ""), emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate = SMangaUpdate(
        manga = { if (fetchDetails) mangaDetails(manga.url) else manga },
        chapters = { if (fetchChapters) episodeList(manga.url) else chapters },
    )

    private suspend fun mangaDetails(id: String): SManga {
        val document = client.get("$baseUrl/webtoon/$id", Fetch.DOCUMENT).asJsoup()
        val info = document.selectFirst(".detail-copy")!!
        val genres = info.detailValue("장르")?.split(",").orEmpty().map { it.trim() }.filter { it.isNotEmpty() }
        return SManga(
            url = id,
            title = info.selectFirst("h1")!!.text(),
            thumbnailUrl = document.selectFirst(".detail-cover")?.absUrl("src"),
            author = info.detailValue("작가"),
            status = info.selectFirst(".status-badge")?.text().toStatus(),
            genres = genres,
            description = MarkdownDescription.Builder()
                .info(info.detailValue("회사"))
                .description(info.selectFirst(".plain-text")?.text())
                .build(),
            contentRating = SManga.ContentRating.Adults.takeIf { genres.any { genre -> genre.contains(ADULT) } },
            readingMode = SManga.ReadingMode.LongStrip,
        )
    }

    private suspend fun episodeList(id: String): List<SChapter> {
        val chapters = mutableListOf<SChapter>()
        var cursor: String? = null
        do {
            val url = "$baseUrl/api/webtoon/$id/episodes".toHttpUrl().newBuilder()
                .apply { cursor?.let { addQueryParameter("cursor", it) } }
                .build()
            val response = client.get(url, Fetch.XHR).parseAs<EpisodesResponse>()
            response.items.forEach { chapters += it.toSChapter() }
            cursor = response.next?.takeIf { it.isNotBlank() }
        } while (cursor != null)
        return chapters
    }

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl/episode/${chapter.url}"

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get("$baseUrl/episode/${chapter.url}", Fetch.DOCUMENT).asJsoup()
        return document.select(".viewer-images img[data-viewer-image]").mapIndexed { index, img ->
            Page(index, imageUrl = img.absUrl("src"))
        }
    }
}

private const val ADULT = "성인"

// The domain keeps its name and only changes its number.
private val NEWTOON_HOST = Regex("""(?:www\.)?newtoon\d+\.asia""")

private fun String?.toStatus() = when (this?.trim()) {
    "연재중" -> SManga.Status.ONGOING
    "완결" -> SManga.Status.COMPLETED
    else -> SManga.Status.UNKNOWN
}

// The detail copy lists facts as "<label>: <value>" paragraphs (장르, 작가, 회사).
private fun Element.detailValue(label: String): String? = select("p").map { it.ownText() }
    .firstOrNull { it.startsWith(label) }
    ?.removePrefix(label)?.trimStart(':', '：', ' ')
    ?.takeIf { it.isNotEmpty() }
