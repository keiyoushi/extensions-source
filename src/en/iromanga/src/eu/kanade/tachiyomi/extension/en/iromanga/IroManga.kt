package eu.kanade.tachiyomi.extension.en.iromanga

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
import keiyoushi.utils.extractNextJs
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

@Source
abstract class IroManga : KeiSource() {

    private val apiUrl get() = "$baseUrl/api"

    override suspend fun getPopularMangaList(page: Int): MangasPage = browse(page, FilterList())

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val url = "$apiUrl/latest".toHttpUrl().newBuilder()
            .addQueryParameter("limit", PAGE_SIZE.toString())
            .build()
        return client.get(url, Fetch.XHR).parseAs<List<SeriesDto>>().toMangasPage(hasNextPage = false)
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        if (query.isBlank()) return browse(page, filters)
        val url = "$apiUrl/search".toHttpUrl().newBuilder()
            .addQueryParameter("q", query.trim())
            .addQueryParameter("limit", PAGE_SIZE.toString())
            .build()
        return client.get(url, Fetch.XHR).parseAs<List<SeriesDto>>().toMangasPage(hasNextPage = false)
    }

    private suspend fun browse(page: Int, filters: FilterList): MangasPage {
        val url = "$apiUrl/browse".toHttpUrl().newBuilder()
            .addQueryParameter("limit", PAGE_SIZE.toString())
            .addQueryParameter("page", page.toString())
            .apply {
                filters.firstInstanceOrNull<SortFilter>()?.value?.let { addQueryParameter("sort", it) }
                filters.firstInstanceOrNull<TypeFilter>()?.value?.let { addQueryParameter("type", it) }
                filters.firstInstanceOrNull<StatusFilter>()?.value?.let { addQueryParameter("status", it) }
                filters.firstInstanceOrNull<GenreFilter>()?.value?.let { addQueryParameter("genre", it) }
            }
            .build()
        val browse = client.get(url, Fetch.XHR).parseAs<BrowseDto>()
        return browse.items.toMangasPage(browse.hasNext)
    }

    private fun List<SeriesDto>.toMangasPage(hasNextPage: Boolean) = MangasPage(map { it.toSManga(baseUrl) }, hasNextPage)

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments[0] != "series") return null
        val slug = url.pathSegments.getOrNull(1)?.ifEmpty { null } ?: return null
        return fetchDetails(slug).toSManga(baseUrl).apply { initialized = true }
    }

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/series/${manga.url}"

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val details = fetchDetails(manga.url)
        return SMangaUpdate(details.toSManga(baseUrl), details.toSChapters())
    }

    private suspend fun fetchDetails(slug: String): DetailsDto = client.get("$apiUrl/series/$slug", Fetch.XHR).parseAs()

    override val supportsRelatedMangas = true

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> = client.get(getMangaUrl(manga), Fetch.DOCUMENT)
        .extractNextJs<RelatedDto> { it is JsonObject && "slug" in it && "related" in it }!!
        .related.map { it.toSManga(baseUrl) }

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl/series/${chapter.url}"

    override suspend fun getPageList(chapter: SChapter): List<Page> = client.get("$apiUrl/series/${chapter.url}", Fetch.XHR).parseAs<ReaderDto>().pages
        .mapIndexed { index, page -> Page(index, imageUrl = baseUrl + page.src) }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement = client.get("$apiUrl/genres", Fetch.XHR).parseAs<List<GenreDto>>().toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList {
        val genres = data?.parseAs<List<GenreDto>>()
        return FilterList(
            listOfNotNull<Filter<*>>(
                Filter.Header("Filters are ignored when searching by text"),
                SortFilter(),
                TypeFilter(),
                StatusFilter(),
                genres?.let { GenreFilter(it) },
            ),
        )
    }

    companion object {
        private const val PAGE_SIZE = 100
    }
}
