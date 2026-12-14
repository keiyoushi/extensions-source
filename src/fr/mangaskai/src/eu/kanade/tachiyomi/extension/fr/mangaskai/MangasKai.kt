package eu.kanade.tachiyomi.extension.fr.mangaskai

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
import keiyoushi.utils.firstInstance
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

@Source
abstract class MangasKai : KeiSource() {

    override fun getMangaUrl(manga: SManga) = "$baseUrl/manga/${manga.url.toSlugs()}/"

    override fun getChapterUrl(chapter: SChapter) = "$baseUrl/manga/${chapter.url.toSlugs()}/"

    override suspend fun getPopularMangaList(page: Int) = getCatalogue().entries().toMangasPage(page, POPULAR)

    override suspend fun getLatestMangaList(page: Int) = getCatalogue().entries().toMangasPage(page, LATEST)

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val words = query.toSearchKey().split(' ').filter(String::isNotEmpty)
        val entryFilters = filters.filterIsInstance<EntryFilter>()

        return getCatalogue().entries()
            .filter { entry -> words.all { it in entry.searchKey } && entryFilters.all { it.matches(entry) } }
            .toMangasPage(page, filters.firstInstance<SortFilter>().selected)
    }

    /** The site sends its whole catalogue at once, and searches, filters and sorts it in the browser. */
    private suspend fun getCatalogue() = client.get("$baseUrl/wp/oeuvres", Fetch.XHR).parseAs<CatalogueDto>()

    private fun List<CatalogueEntry>.toMangasPage(page: Int, order: Comparator<CatalogueEntry>): MangasPage {
        val end = page * PAGE_SIZE

        return MangasPage(
            mangas = sortedWith(order).drop(end - PAGE_SIZE).take(PAGE_SIZE).map { it.toSManga() },
            hasNextPage = size > end,
        )
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        val base = baseUrl.toHttpUrl()
        if (url.host.removePrefix("www.") !in setOf(base.host, OLD_HOST)) return null
        if (url.pathSegments.first() !in SERIES_PATHS) return null

        return getSeries(url.encodedPath).toSManga(base)
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val series = getSeries(manga.url)
        val base = baseUrl.toHttpUrl()

        return SMangaUpdate(series.toSManga(base), series.toSChapters(base))
    }

    private suspend fun getSeries(url: String) = client.get("$baseUrl/wp/fiche/${url.toSlugs().substringBefore('/')}", Fetch.XHR)
        .parseAs<SeriesResponse>()
        .series

    override suspend fun getPageList(chapter: SChapter): List<Page> = client.get("$baseUrl/wp/chapitre/${chapter.url.toSlugs()}", Fetch.XHR)
        .parseAs<PagesDto>()
        .toPages(baseUrl.toHttpUrl())

    override val supportsFilterFetching get() = true

    override suspend fun fetchFilterData() = getCatalogue().genreNames.toJsonElement()

    override fun getFilterList(data: JsonElement?) = FilterList(
        listOfNotNull(
            SortFilter(),
            TypeFilter(),
            StatusFilter(),
            RatingFilter(),
            ChapterMinFilter(),
            ChapterMaxFilter(),
            data?.let { GenreFilter(it.parseAs()) },
        ),
    )
}

/** Reduces a path to `series` or `series/chapter`. Libraries from before the move can hold the old site's full paths. */
internal fun String.toSlugs() = substringBefore('?')
    .split('/')
    .filter { it.isNotEmpty() && it !in SERIES_PATHS }
    .joinToString("/")

private const val OLD_HOST = "mangas-origines.fr"
private val SERIES_PATHS = setOf("manga", "oeuvre", "catalogues")
private const val PAGE_SIZE = 36
