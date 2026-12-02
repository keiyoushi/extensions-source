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
        // The ToonTop details payload omits the author, description and genres; parse the
        // page's details instead, as the review asked for this site.
        val base = super.fetchMangaUpdate(manga, chapters, false, fetchChapters)
        return SMangaUpdate(
            if (fetchDetails) parseDetails(manga) else base.manga(),
            base.chapters(),
        )
    }

    private suspend fun parseDetails(manga: SManga): SManga {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        val authors = document.select("a[href^=/authors/]")
            .map { it.text().trim() }
            .filter { it.isNotEmpty() }
            .distinct()
        val genres = document.select("a[href^=/genres/]")
            .map { it.text().trim() }
            .filter { it.isNotEmpty() }
            .distinct()
        val status = document.select("div.flex.gap-3.border-b")
            .firstOrNull { it.text().trim().startsWith("Status ") }
            ?.text()?.removePrefix("Status ")?.trim()
        val description = document.select("p").maxByOrNull { it.text().length }?.text()?.trim()

        return manga.apply {
            title = document.selectFirst("h1")?.text()?.trim() ?: title
            thumbnail_url = document.selectFirst("meta[property=og:image]")?.attr("content") ?: thumbnail_url
            author = authors.getOrNull(0) ?: author
            artist = authors.getOrNull(1) ?: author
            genre = genres.joinToString(", ").ifEmpty { genre }
            this.status = when (status?.lowercase()) {
                "ongoing" -> SManga.ONGOING
                "completed" -> SManga.COMPLETED
                "hiatus" -> SManga.ON_HIATUS
                else -> this.status
            }
            this.description = description ?: this.description
            initialized = true
        }
    }
}
