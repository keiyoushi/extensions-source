package eu.kanade.tachiyomi.extension.ru.webfandom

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
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

@Source
abstract class Webfandom : KeiSource() {

    private val apiUrl get() = "https://${baseUrl.toHttpUrl().host}/api/v1"

    override suspend fun getPopularMangaList(page: Int): MangasPage = requestCatalog(page, "-views")

    override suspend fun getLatestMangaList(page: Int): MangasPage = requestCatalog(page, "-date_publication")

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage = requestCatalog(page, "-views", query, filters)

    private suspend fun requestCatalog(page: Int, sortBy: String, query: String? = null, filters: FilterList? = null): MangasPage {
        var sort = sortBy
        val url = apiUrl.toHttpUrl().newBuilder().apply {
            addPathSegments("catalog/publications/")

            if (!query.isNullOrEmpty()) {
                addQueryParameter("search", query)
            } else {
                filters?.forEach { filter ->
                    when (filter) {
                        is GenreFilter -> filter.selected?.let { addQueryParameter("genres", it.joinToString(",")) }
                        is TagsFilter -> filter.selected?.let { addQueryParameter("tags", it.joinToString(",")) }
                        is CategoriesFilter -> filter.selected?.let { addQueryParameter("categories_manga", it.joinToString(",")) }
                        is StatusFilter -> filter.selected?.let { addQueryParameter("publication_status", it.joinToString(",")) }
                        is OrderBy -> sort = "${filter.order}${filter.selected}"
                        else -> {}
                    }
                }
            }

            addQueryParameter("limit", PAGINATION.toString())
            if (page > 1) addQueryParameter("offset", ((page - 1) * PAGINATION).toString())
            addQueryParameter("type", "MANGA")
            addQueryParameter("sort", sort)
        }.build()

        val data = client.get(url, Fetch.XHR).parseAs<Wrapper<CatalogManga>>()
        val hasNextPage = (page * PAGINATION) < data.count
        val manga = data.results.map { it.toSManga(baseUrl) }

        return MangasPage(manga, hasNextPage)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host == baseUrl.toHttpUrl().host && url.pathSegments[0] == "publications" && url.pathSegments[1].length > 1) {
            val tmpManga = SManga(
                url = url.pathSegments[1],
                title = "Temp title",
            )
            return getMangaUpdate(tmpManga, emptyList(), fetchDetails = true, fetchChapters = false).manga()
        }

        return null
    }

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/publications/${manga.url}"

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate = SMangaUpdate(
        manga = {
            if (fetchDetails) {
                val url = "$apiUrl/catalog/publications/${manga.url}/"
                client.get(url, Fetch.XHR).parseAs<SMangaDto>().toSManga(baseUrl)
            } else {
                manga
            }
        },
        chapters = {
            if (fetchChapters) {
                val chaptersUrl = "$apiUrl/catalog/publications/${manga.url}/chapters/?ordering=desc&limit=100000"
                val data = client.get(chaptersUrl, Fetch.XHR).parseAs<Wrapper<ChapterResponseDto>>()
                data.results.map { it.toSChapter() }
            } else {
                chapters
            }
        },
    )

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl/reader/manga/${chapter.url}"

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val data = client.get("$apiUrl/catalog/publication_chapters/${chapter.url}/", Fetch.XHR).parseAs<PagesResponseDto>().content
        return data.map {
            Page(it.number, imageUrl = baseUrl.toHttpUrl().resolve(it.image)!!.toString())
        }
    }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement = coroutineScope {
        val genres = async {
            client.get("$apiUrl/catalog/genres/list/?limit=100000", Fetch.XHR).use {
                it.parseAs<Wrapper<FilterElement>>().results.sortedBy { dto -> dto.name }.map { dto -> dto.name to dto.slug }
            }
        }
        val tags = async {
            client.get("$apiUrl/catalog/tags/list/?limit=100000", Fetch.XHR).use {
                it.parseAs<Wrapper<FilterElement>>().results.sortedBy { dto -> dto.name }.map { dto -> dto.name to dto.slug }
            }
        }
        val categories = async {
            client.get("$apiUrl/catalog/categories_manga/list/?limit=100000", Fetch.XHR).use {
                it.parseAs<Wrapper<FilterElement>>().results.map { dto -> dto.name to dto.slug }
            }
        }

        FiltersDto(
            genres = genres.await(),
            tags = tags.await(),
            categories = categories.await(),
        ).toJsonElement()
    }

    override fun getFilterList(data: JsonElement?): FilterList {
        val filters = mutableListOf<Filter<*>>()

        filters.add(Filter.Header("Фильтры не работают при поиске по названию"))
        filters.add(OrderBy())

        data?.parseAs<FiltersDto>()?.let {
            if (it.genres?.isNotEmpty() == true) filters.add(GenreFilter(it.genres))
            if (it.tags?.isNotEmpty() == true) filters.add(TagsFilter(it.tags))
            if (it.categories?.isNotEmpty() == true) filters.add(CategoriesFilter(it.categories))
        }

        filters.add(StatusFilter())

        return FilterList(filters)
    }

    companion object {
        private const val PAGINATION = 40
    }
}
