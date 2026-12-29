package eu.kanade.tachiyomi.extension.id.mgkomik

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
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.tryParse
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import kotlin.time.Instant

@Source
abstract class MGKomik : KeiSource() {
    override val supportsRelatedMangas get() = true

    override suspend fun getPopularMangaList(page: Int): MangasPage = browse(page) {
        addQueryParameter("order", "trending")
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage = browse(page) {
        addQueryParameter("order", "latest")
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage = browse(page) {
        if (query.isNotBlank()) {
            addQueryParameter("q", query.trim())
        }
        filters.filterIsInstance<UriFilter>().forEach { it.addToUri(this) }
    }

    private suspend fun browse(page: Int, params: HttpUrl.Builder.() -> Unit): MangasPage {
        val url = baseUrl.toHttpUrl().newBuilder()
            .addPathSegments("api/browse")
            .apply(params)
            .addQueryParameter("page", page.toString())
            .build()
        val data = client.get(url, Fetch.XHR).parseAs<BrowseDto>()
        val mangas = Jsoup.parseBodyFragment(data.html, baseUrl).select("article.card").map(::mangaFromCard)
        return MangasPage(mangas, data.page < data.pages)
    }

    private fun mangaFromCard(card: Element): SManga {
        val cover = card.selectFirst("a.card-cover")!!
        return SManga(
            url = cover.absUrl("href").toHttpUrl().encodedPath,
            title = card.selectFirst(".card-title")!!.text(),
            thumbnailUrl = cover.selectFirst("> img")?.absUrl("src"),
        )
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments.firstOrNull() != "komik") return null
        val slug = url.pathSegments.getOrNull(1)?.takeIf { it.isNotEmpty() } ?: return null
        return getMangaUpdate(SManga(url = "/komik/$slug/", title = ""), emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        return SMangaUpdate(parseMangaDetails(document, manga.url), parseChapterList(document))
    }

    private fun parseMangaDetails(document: Document, url: String): SManga {
        val info = document.select("dl.info-table > div").associate {
            it.selectFirst("dt")!!.text() to it.selectFirst("dd")!!.text().takeUnless { value -> value == "-" }
        }
        return SManga(
            url = url,
            title = document.selectFirst("h1.d-title")!!.text(),
            thumbnailUrl = document.selectFirst("#dCover")?.absUrl("src"),
            author = info["Author"],
            artist = info["Artist"],
            description = MarkdownDescription.Builder()
                .description(document.selectFirst(".info-syn .syn-body"))
                .build(),
            rating = SManga.Rating.of(
                document.selectFirst("#rateAvg")?.text()?.toDoubleOrNull(),
                max = 5,
                votes = document.selectFirst("#rateVotes")?.text()?.substringBefore(" ")?.toIntOrNull(),
            ),
            extraInfo = listOf(SManga.ExtraInfo("Rilis", info["Rilis"])),
            altTitles = document.select(".info-alts li").map { it.text() },
            genres = document.select(".d-genres a.chip").map { it.text() },
            status = when (document.selectFirst(".d-badges [class*=st-txt-]")?.text()?.lowercase()) {
                "ongoing" -> SManga.Status.ONGOING
                "completed" -> SManga.Status.COMPLETED
                "hiatus" -> SManga.Status.ON_HIATUS
                else -> SManga.Status.UNKNOWN
            },
        )
    }

    private fun parseChapterList(document: Document): List<SChapter> = document.select("#chList > li").map { item ->
        val link = item.selectFirst("a")!!
        SChapter(
            url = link.absUrl("href").toHttpUrl().encodedPath,
            name = link.selectFirst(".ch-name")!!.text(),
            number = item.attr("data-n").toDoubleOrNull() ?: Double.NaN,
            dateUpload = Instant.tryParse(link.selectFirst("time")?.attr("datetime")),
        )
    }

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        .select("[data-dpane=mirip] article.card")
        .map(::mangaFromCard)

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        return document.select("figure.rd-page img").mapIndexed { index, img ->
            Page(index, imageUrl = img.absUrl("src"))
        }
    }

    override val supportsFilterFetching get() = true

    override suspend fun fetchFilterData(): JsonElement {
        val document = client.get("$baseUrl/search/", Fetch.DOCUMENT).asJsoup()
        return FilterData(
            genres = document.select("#genrePick button[data-g]").map { it.ownText() to it.attr("data-g") },
            years = document.select("select[name=year] option[value~=.]").map { it.attr("value") },
        ).toJsonElement()
    }

    override fun getFilterList(data: JsonElement?): FilterList {
        val filterData = data?.parseAs<FilterData>()
        return FilterList(
            listOfNotNull<Filter<*>>(
                SortFilter(),
                TypeFilter(),
                StatusFilter(),
                ProjectFilter(),
                filterData?.let { YearFilter(it.years) },
                MinChaptersFilter(),
                MaxChaptersFilter(),
                filterData?.let { OperatorFilter() },
                filterData?.let { GenreFilter(it.genres) },
            ),
        )
    }

    private fun getUrl(path: String): String = "$baseUrl/${path.removePrefix("/")}"

    override fun getMangaUrl(manga: SManga): String = getUrl(manga.url)

    override fun getChapterUrl(chapter: SChapter): String = getUrl(chapter.url)
}
