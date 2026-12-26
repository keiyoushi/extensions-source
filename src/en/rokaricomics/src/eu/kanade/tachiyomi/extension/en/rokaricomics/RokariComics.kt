package eu.kanade.tachiyomi.extension.en.rokaricomics

import eu.kanade.tachiyomi.multisrc.mangathemesia.MangaThemesiaAlt
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl.Companion.toHttpUrl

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

    // Filter out chapters that have the coin cost indicator (paywalled chapters)
    // These chapters have a span with "text-gold" class containing the coin price
    override fun chapterListSelector() = "#chapterlist li:has(div.chbox):has(div.eph-num):has(a[href]):not(:has(.text-gold))"

    override fun getFilterList(data: JsonElement?): FilterList {
        val filters = super.getFilterList(data).filterNot { it is AuthorFilter || it is YearFilter }
        return FilterList(filters)
    }
}
