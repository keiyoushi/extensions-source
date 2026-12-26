package eu.kanade.tachiyomi.extension.en.mangablaze

import eu.kanade.tachiyomi.multisrc.madara.GenreRoute
import eu.kanade.tachiyomi.multisrc.madara.MadaraNoAjax
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.SManga
import keiyoushi.utils.asJsoup
import keiyoushi.utils.parseAs
import keiyoushi.utils.parseCount
import keiyoushi.utils.toJsonElement
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

@Source
abstract class MangaBlaze : MadaraNoAjax() {

    override val supportsPostId = false
    override val chapterMode = ChapterMode.MangaAjax
    override val orderQueryParameter = "orderby"
    override val searchQueryParameter = "q"

    override suspend fun getPopularMangaList(page: Int) = archivePage(page, "popular")

    override suspend fun getLatestMangaList(page: Int) = archivePage(page, "")

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = archiveUrlBuilder(page, "", "/$mangaSubString/", query.trim()).apply {
            filters.filterIsInstance<OptionFilter>().filter { it.selected.isNotEmpty() }.forEach { addQueryParameter(it.parameter, it.selected) }
        }.build()
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        return MangasPage(parseArchive(document), document.selectFirst(nextPageSelector()) != null)
    }

    override fun archiveSelector() = "a.acard"
    override val archiveUrlSelector = "a.acard"
    override fun archiveTitle(element: Element, link: Element) = element.selectFirst(".ac-t")!!.text()
    override fun nextPageSelector() = ".pager a.next"
    override fun processThumbnail(url: String?, fromSearch: Boolean) = url?.withoutWordPressSize()

    override val mangaDetailsSelectorTitle = "h1.htitle"
    override val mangaDetailsSelectorAuthor = ".sir:contains(Author) a"
    override val mangaDetailsSelectorArtist = ".sir:contains(Artist) a"
    override val mangaDetailsSelectorStatus = ".sir:contains(Status) .v"
    override val mangaDetailsSelectorDescription = ".syn"
    override val mangaDetailsSelectorThumbnail = ".poster img"
    override val mangaDetailsSelectorGenre = ".genres a.genre"
    override val seriesTypeSelector = ".sir:contains(Type) .v"

    override fun parseDetails(document: Document, id: String, preserveUrl: String?) = super.parseDetails(document, id, preserveUrl).apply {
        altTitles = document.select(".halt-tag").eachText()
        stats = SManga.Stats(views = document.selectFirst(".hinfo .hi:contains(view) b")?.text()?.parseCount())
        extraInfo = listOf(SManga.ExtraInfo("Released", document.selectFirst(".sir:contains(Released) .v")?.text()))
    }

    override val pageListParseSelector = "div.pg"

    override suspend fun fetchFilterData(): JsonElement = client.get("$baseUrl/$mangaSubString/", Fetch.DOCUMENT).asJsoup()
        .select("a.gchip:not(.on)")
        .map { link ->
            val slug = link.absUrl("href").toHttpUrl().queryParameter("genre")!!
            GenreRoute(link.text(), slug, "/$genreDirectory/$slug/")
        }
        .toJsonElement()

    override fun getFilterList(data: JsonElement?) = getFilters(data?.parseAs<List<GenreRoute>>())
}
