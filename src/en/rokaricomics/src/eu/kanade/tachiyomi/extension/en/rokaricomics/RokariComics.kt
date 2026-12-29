package eu.kanade.tachiyomi.extension.en.rokaricomics

import eu.kanade.tachiyomi.multisrc.mangathemesia.MangaThemesiaAlt
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.parseCount
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

@Source
abstract class RokariComics : MangaThemesiaAlt() {
    // The word search sorts by relevance and takes no filter, the catalogue does the opposite
    override fun searchMangaUrl(page: Int, query: String, filters: FilterList) = if (query.isEmpty() || filters.any { it.isSet() }) {
        super.searchMangaUrl(page, query, filters)
    } else {
        "$baseUrl/page/$page/".toHttpUrl().newBuilder().addQueryParameter("s", query)
    }

    private fun Filter<*>.isSet() = when (this) {
        is SelectFilter -> state != 0
        is GenreListFilter -> state.any { !it.isIgnored() }
        else -> false
    }

    // The selectors of the theme also match the "Author" label of the comments
    override val seriesAuthorSelector = ".infotable tr:contains(Author) td:last-child"
    override val seriesArtistSelector = ".infotable tr:contains(Artist) td:last-child"

    override fun mangaDetailsParse(document: Document) = super.mangaDetailsParse(document).apply {
        stats = SManga.Stats(followers = document.selectFirst(".bmc")?.text()?.parseCount())
    }

    // A chapter to buy shows its price
    override fun chapterFromElement(element: Element) = super.chapterFromElement(element).apply {
        if (element.selectFirst(".text-gold") != null) contentAccess = SChapter.ContentAccess.Locked
    }

    override fun getFilterList(data: JsonElement?): FilterList {
        val filters = super.getFilterList(data).filterNot { it is AuthorFilter || it is YearFilter }
        return FilterList(filters)
    }
}
