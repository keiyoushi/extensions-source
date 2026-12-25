package eu.kanade.tachiyomi.extension.en.allporncomic

import eu.kanade.tachiyomi.multisrc.madara.MadaraNoAjax
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.asJsoup
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.int
import keiyoushi.utils.parseAs
import keiyoushi.utils.parseCount
import keiyoushi.utils.string
import keiyoushi.utils.toJsonElement
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

@Source
abstract class AllPornComic : MadaraNoAjax() {
    override val mangaSubString = "porncomic"
    override val supportsPostId = false

    override fun archiveSelector() = "div.page-item-detail, .mdr-sr-card"
    override val archiveUrlSelector = ".mdr-cg-title a, .mdr-sr-title a"
    override val mangaDetailsSelectorTitle = ".mdr-ci-title"
    override val mangaDetailsSelectorThumbnail = ".mdr-ci-cover img"
    override val mangaDetailsSelectorStatus = ".mdr-ci-pill[class*=status-]"
    override val mangaDetailsSelectorGenre = ".mdr-ci-details dt:contains(Genre) + dd a"
    override val mangaDetailsSelectorArtist = ".mdr-ci-details dt:contains(Artist) + dd a"
    override val seriesTypeSelector = ".mdr-ci-pill:not([class*=status-])"
    override val chapterNameSelector = ".mdr-ct-name"

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val sort = filters.firstInstanceOrNull<SortFilter>()?.value.orEmpty()
        val genre = filters.firstInstanceOrNull<GenreFilter>()?.value
        if (query.isBlank()) return archivePage(page, sort, genre?.path ?: "/$mangaSubString/")

        val url = searchUrlBuilder(page, query).apply {
            if (sort.isNotEmpty()) addQueryParameter(orderQueryParameter, sort)
            // Genre filter of the site's Ajax Search Pro form
            genre?.let {
                addQueryParameter("asp_active", "1")
                addQueryParameter("p_asid", "2")
                addQueryParameter("p_asp_data", "1")
                addQueryParameter("termset[wp-manga-genre][]", it.id.toString())
            }
        }.build()
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        return MangasPage(parseArchive(document), document.selectFirst(nextPageSelector()) != null)
    }

    override fun parseDetails(document: Document, id: String, preserveUrl: String?) = super.parseDetails(document, id, preserveUrl).apply {
        altTitles = document.select(".mdr-ci-alt").eachText()
        rating = SManga.Rating.of(
            value = document.selectFirst(".is-rating b")?.ownText()?.toDoubleOrNull(),
            max = 5,
            votes = document.selectFirst(".is-rating > span")?.text()?.parseCount(),
        )
        stats = SManga.Stats(followers = document.selectFirst(".mdc-lib-stat b")?.text()?.parseCount())
        extraInfo = listOf("Series", "Characters", "Groups", "Uploaded by").map { label ->
            SManga.ExtraInfo(label, document.select(".mdr-ci-details dt:contains($label) + dd a").eachText())
        }
    }

    override fun chapterFromElement(element: Element, mangaPath: String) = super.chapterFromElement(element, mangaPath)?.apply {
        thumbnail = element.selectFirst(".mdr-ct-thumb img")?.let(::imageFromElement)?.let { SChapter.Thumbnail(it, 2.0 / 3) }
        note = element.selectFirst(".mdr-ct-pages")?.text()
        stats = SChapter.Stats(views = element.attr("data-views").toLongOrNull())
    }

    override fun getFilterList(data: JsonElement?): FilterList {
        val genres = data?.parseAs<List<Genre>>().orEmpty()
        return FilterList(
            buildList {
                add(SortFilter(intl["order_by_filter_title"], orderByFilterOptions))
                if (genres.isNotEmpty()) add(GenreFilter(intl["genre_filter_title"], intl["adult_content_filter_all"], genres))
            },
        )
    }

    // Rows are [id, name, count, url]
    override suspend fun fetchFilterData(): JsonElement = client.get("$baseUrl/wp-json/madara-child/v1/genres", Fetch.XHR)
        .parseAs<List<JsonArray>>()
        .map { Genre(it[0].int, it[1].string, it[3].string.toHttpUrl().encodedPath) }
        .toJsonElement()
}
