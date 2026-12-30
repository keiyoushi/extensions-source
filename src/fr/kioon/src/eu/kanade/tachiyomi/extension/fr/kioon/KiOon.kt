package eu.kanade.tachiyomi.extension.fr.kioon

import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.extractNextJs
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.string
import keiyoushi.utils.toJsonElement
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

@Source
abstract class KiOon : KeiSource() {

    private val apiUrl get() = baseUrl.replace("://", "://api.")

    override val supportsRelatedMangas = true

    override suspend fun getPopularMangaList(page: Int) = getSearchMangaList(page, "", FilterList())

    override suspend fun getLatestMangaList(page: Int) = getCatalogue()
        .sortedByDescending { it.date }
        .toMangasPage()

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val year = filters.firstInstanceOrNull<YearFilter>()?.selected
        val series = getCatalogue()
            .filter { year == null || it.year == year }
            .filter { it.matches(query.trim()) }

        return when (filters.firstInstanceOrNull<SortFilter>()?.selected) {
            SortOrder.NEWEST -> series.sortedByDescending { it.date }
            SortOrder.OLDEST -> series.sortedBy { it.date }
            else -> series
        }.toMangasPage()
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        if (url.pathSegments[0] !in setOf("series", "lecture-en-ligne")) return null
        val slug = url.pathSegments.getOrNull(1) ?: return null

        return getSeries(slug)?.toSManga()
    }

    override fun getMangaUrl(manga: SManga) = "$baseUrl/series/${manga.url}"

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val series = getSeries(manga.url) ?: error("Série introuvable")

        return SMangaUpdate(series.toSManga(), series.toSChapterList())
    }

    override suspend fun getRelatedMangaList(manga: SManga) = getSeries(manga.url)
        ?.related.orEmpty()
        .map { it.toSManga() }

    override fun getChapterUrl(chapter: SChapter): String {
        val slug = chapter.memo["slug"]!!.string
        val volume = chapter.memo["volume"]?.string
        val readerUrl = "$baseUrl/lecture-en-ligne/$slug/chapitre/1"

        return if (volume == null) readerUrl else "$readerUrl?volume=$volume"
    }

    override suspend fun getPageList(chapter: SChapter) = client.get(getChapterUrl(chapter), Fetch.DOCUMENT)
        .extractNextJs<ReaderDto>()
        ?.toPageList().orEmpty()

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement = getCatalogue()
        .map { it.year }
        .distinct()
        .sortedDescending()
        .toJsonElement()

    override fun getFilterList(data: JsonElement?) = FilterList(
        listOfNotNull(
            SortFilter(),
            data?.let { YearFilter(it.parseAs<List<Int>>()) },
        ),
    )

    private suspend fun getCatalogue() = client.get("$apiUrl/catalogue/", Fetch.XHR)
        .parseAs<CatalogueDto>()
        .series

    private suspend fun getSeries(slug: String) = client.get("$baseUrl/series/$slug", Fetch.DOCUMENT)
        .extractNextJs<SeriesPageDto>()
        ?.serie

    private fun List<SeriesDto>.toMangasPage() = MangasPage(map { it.toSManga() }, false)
}
