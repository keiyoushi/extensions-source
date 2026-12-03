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
import keiyoushi.utils.firstInstanceOrNull

@Source
abstract class ToonTop : MangaKSource() {

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        // ToonTop answers a text query combined with a Tag filter with an empty result; the Tag
        // filter wins here. The shared theme sends both for the other sites.
        val tag = filters.firstInstanceOrNull<TagFilter>()?.state.orEmpty()
        return super.getSearchMangaList(page, if (tag.isNotBlank()) "" else query, filters)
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
