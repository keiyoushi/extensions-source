package eu.kanade.tachiyomi.extension.en.toondex

import eu.kanade.tachiyomi.source.model.Filter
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
import keiyoushi.utils.parseAs
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.time.format.DateTimeFormatter
import java.util.Locale

@Source
abstract class Toondex : KeiSource() {

    override suspend fun getPopularMangaList(page: Int) = getMangaList("most-view", page)

    override suspend fun getLatestMangaList(page: Int) = getMangaList("latest-updates", page)

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        if (query.isNotEmpty()) return getMangaList("search", page, query)
        return getMangaList(filters.filterIsInstance<RouteFilter>().firstNotNullOfOrNull { it.route } ?: "most-view", page)
    }

    private suspend fun getMangaList(route: String, page: Int, query: String? = null): MangasPage {
        val url = "$baseUrl/$route/$page/".toHttpUrl().newBuilder()
            .apply { if (query != null) addQueryParameter("q", query) }
            .build()
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        return MangasPage(document.toMangaList(), document.selectFirst("a:has(.fa-angle-right)") != null)
    }

    // The cover and the title of a card are in the same link or in a link each
    private fun Element.toMangaList() = select("a:has(h2.box-title)").map { link ->
        val path = link.attr("href")
        SManga(
            url = path.toSlug(),
            title = link.selectFirst("h2")!!.text(),
            thumbnailUrl = selectFirst("a[href=$path] img")?.absUrl("src"),
        )
    }

    private fun String.toSlug() = removePrefix("/comics/").removeSuffix("/")

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments[0] != "comics") return null
        val slug = url.pathSegments.getOrNull(1)?.takeIf { it.isNotEmpty() } ?: return null
        return getMangaUpdate(SManga(url = slug, title = ""), emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override val supportsRelatedMangas = true

    override suspend fun getRelatedMangaList(manga: SManga) = getMangaPage(manga)
        .selectFirst("h2:contains(You May Also Like) + div")?.toMangaList().orEmpty()

    override fun getMangaUrl(manga: SManga) = "$baseUrl/comics/${manga.url}/"

    private suspend fun getMangaPage(manga: SManga) = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = getMangaPage(manga)
        return SMangaUpdate(document.toSManga(manga.url), document.toSChapterList())
    }

    private fun Document.toSManga(slug: String): SManga {
        fun row(label: String) = selectFirst("td:contains($label:) + td")
        val type = row("Categories")?.text()

        return SManga(
            url = slug,
            title = selectFirst("h1")!!.text(),
            altTitles = row("Alternative Names")?.text()?.split(" / ").orEmpty(),
            thumbnailUrl = selectFirst("img[src*=/media/]")?.absUrl("src"),
            artist = row("Artists")?.select("a")?.eachText()?.joinToString(),
            author = row("Authors")?.select("a")?.eachText()?.joinToString(),
            status = when (row("Status")?.text()) {
                "OnGoing" -> SManga.Status.ONGOING
                "Completed" -> SManga.Status.COMPLETED
                "Hiatus" -> SManga.Status.ON_HIATUS
                else -> SManga.Status.UNKNOWN
            },
            originalLanguage = when (type) {
                "Manga" -> "ja"
                "Manhwa" -> "ko"
                else -> null
            },
            // The page holds the rating as a script string, with escaped quotes
            rating = selectFirst(".star-rating")?.attr("x-data")
                ?.substringAfter("'")?.substringBefore("'")?.replace("\\u0022", "\"")
                ?.parseAs<StarRating>()?.toRating(),
            description = MarkdownDescription.Builder().description(selectFirst("h2:contains(Summary) + div"), keepNewlines = true).build(),
            genres = row("Genres")?.select("a")?.eachText().orEmpty() + listOfNotNull(type),
        )
    }

    private fun Document.toSChapterList() = select("#chapters-box li a").map {
        SChapter(
            url = it.attr("href").toSlug(),
            name = it.selectFirst(".font-medium")!!.text(),
            dateUpload = DATE_FORMAT.tryParseDate(it.selectFirst(".font-medium + div")?.text()),
        )
    }

    override fun getChapterUrl(chapter: SChapter) = "$baseUrl/comics/${chapter.url}/"

    override suspend fun getPageList(chapter: SChapter) = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        .select("img[id^=row-]")
        .mapIndexed { index, img -> Page(index, imageUrl = img.absUrl("data-src").ifEmpty { img.absUrl("src") }) }

    override fun getFilterList(data: JsonElement?) = FilterList(
        Filter.Header("Ignored by text search. Only the first one set is used."),
        ListFilter(),
        TypeFilter(),
        GenreFilter(),
    )

    companion object {
        private val DATE_FORMAT = DateTimeFormatter.ofPattern("MMMM dd, yyyy", Locale.ENGLISH)
    }
}
