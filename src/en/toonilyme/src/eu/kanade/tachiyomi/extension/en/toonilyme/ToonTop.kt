package eu.kanade.tachiyomi.extension.en.toonilyme

import eu.kanade.tachiyomi.multisrc.mangak.MangaKSource
import eu.kanade.tachiyomi.multisrc.mangak.TagFilter
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.SMangaUpdate
import keiyoushi.utils.asJsoup

@Source
abstract class ToonTop : MangaKSource() {

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        // ToonTop answers a text query and a Tag filter together with an empty page, so only
        // one can go out. The text box is what the user searched for, so the query wins:
        // drop the Tag filter while text is present. A tag on its own still filters; Comizy
        // and MangaK accept both and intersect them.
        val effectiveFilters = if (query.isNotBlank()) {
            FilterList(filters.filterNot { it is TagFilter })
        } else {
            filters
        }
        return super.getSearchMangaList(page, query, effectiveFilters)
    }

    override suspend fun fetchMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val update = super.fetchMangaUpdate(manga, chapters, fetchDetails, fetchChapters)
        if (!fetchDetails) return update

        // The theme reads the details from the page's embedded JSON, rating line included.
        // A work whose genre list is empty there still lists its genres as page links.
        val details = update.manga()
        if (details.genre.isNullOrBlank()) {
            details.genre = fetchPageGenres(getMangaUrl(manga))
        }
        return SMangaUpdate(details, update.chapters())
    }

    private suspend fun fetchPageGenres(url: String): String? = client.get(url, Fetch.DOCUMENT)
        .asJsoup()
        .select("a[href^=/genres/]")
        .map { it.text().trim() }
        .filter { it.isNotEmpty() }
        .distinct()
        .joinToString(", ")
        .ifEmpty { null }
}
