package eu.kanade.tachiyomi.extension.en.mangamikan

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
import keiyoushi.utils.comicTypeLanguage
import keiyoushi.utils.parseAs
import keiyoushi.utils.parseCount
import keiyoushi.utils.textOrNull
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.tryParse
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import kotlin.time.Instant

@Source
abstract class MangaMikan : KeiSource() {

    override suspend fun getPopularMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList(SortFilter(SortFilter.POPULAR)))

    override suspend fun getLatestMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList(SortFilter()))

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = "$baseUrl/browse".toHttpUrl().newBuilder().apply {
            if (query.isNotBlank()) addQueryParameter("q", query.trim())
            filters.filterIsInstance<SelectFilter>().forEach { it.addTo(this) }
            addQueryParameter("per_page", "48")
            addQueryParameter("page", page.toString())
        }.build()
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        val mangas = document.select("main article.card").map(::mangaFromElement)
        return MangasPage(
            mangas = mangas,
            hasNextPage = mangas.isNotEmpty() && document.selectFirst("nav.pager a[rel=next]") != null,
        )
    }

    private fun mangaFromElement(card: Element): SManga {
        val link = card.selectFirst(".card__title a")!!
        return SManga(
            url = link.attr("href").substringAfterLast('/'),
            title = link.text(),
            thumbnailUrl = card.selectFirst("img")?.absUrl("src"),
        )
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val id = url.pathSegments.getOrNull(1)?.takeIf(String::isNotEmpty) ?: return null
        val slug = when (url.pathSegments[0]) {
            "title" -> id
            "read" -> client.get(url, Fetch.DOCUMENT).asJsoup().selectFirst("[data-manga-slug]")!!.attr("data-manga-slug")
            else -> return null
        }
        return getMangaUpdate(SManga(url = slug, title = ""), emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/title/${manga.url}"

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        return SMangaUpdate(
            manga = parseDetails(manga.url, document),
            chapters = document.select(".chapterlist li").map(::chapterFromElement),
        )
    }

    private fun parseDetails(slug: String, document: Document): SManga {
        val info = document.selectFirst(".book__info")!!
        // "Ongoing · By Naruki · 2021", where the author and the year can be missing
        val credit = info.selectFirst(".book__credit")!!.text().split(" · ")
        val genres = info.select("nav.chips a").eachText()
        return SManga(
            url = slug,
            title = info.selectFirst("h1")!!.text(),
            altTitles = info.selectFirst(".book__alt")?.text()?.split("; ").orEmpty(),
            thumbnailUrl = document.selectFirst(".book__cover img")?.absUrl("src"),
            author = credit.firstOrNull { it.startsWith("By ") }?.removePrefix("By "),
            status = when (credit[0]) {
                "Ongoing" -> SManga.Status.ONGOING
                "Completed" -> SManga.Status.COMPLETED
                "Hiatus" -> SManga.Status.ON_HIATUS
                else -> SManga.Status.UNKNOWN
            },
            originalLanguage = genres.firstNotNullOfOrNull(::comicTypeLanguage),
            description = MarkdownDescription.Builder().description(document.selectFirst(".synopsis .clamp")).build(),
            genres = genres,
            extraInfo = listOf(SManga.ExtraInfo("Year", credit.firstOrNull(YEAR_REGEX::matches))),
            stats = SManga.Stats(views = info.select("dt:contains(Views) + dd").textOrNull()?.parseCount()),
        )
    }

    private fun chapterFromElement(row: Element) = SChapter(
        url = row.attr("data-chapter-id"),
        name = row.selectFirst(".chapterlist__name")!!.ownText(),
        dateUpload = Instant.tryParse(row.selectFirst("time")?.attr("datetime")),
    )

    override val supportsRelatedMangas = true

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        .select("section[aria-labelledby=related-title] article.card")
        .map(::mangaFromElement)

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl/read/${chapter.url}"

    override suspend fun getPageList(chapter: SChapter): List<Page> = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        .select("figure.rpage img")
        .mapIndexed { index, image -> Page(index, imageUrl = image.absUrl("src")) }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement = client.get("$baseUrl/browse", Fetch.DOCUMENT).asJsoup()
        .select("select[name=genre] option")
        .associate { it.text() to it.attr("value") }
        .toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList = FilterList(
        listOfNotNull(
            SortFilter(),
            StatusFilter(),
            data?.parseAs<Map<String, String>>()?.let(::GenreFilter),
        ),
    )

    companion object {
        private val YEAR_REGEX = Regex("""\d{4}""")
    }
}
