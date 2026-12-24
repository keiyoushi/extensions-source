package eu.kanade.tachiyomi.extension.uk.uamanga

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
import keiyoushi.utils.asJsoup
import keiyoushi.utils.parseAs
import keiyoushi.utils.string
import keiyoushi.utils.toJsonElement
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonElement
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

@Source
abstract class UAManga : KeiSource() {

    private val apiHeaders: Headers get() = headersBuilder().set("accept", "application/json").build()

    override suspend fun getPopularMangaList(page: Int): MangasPage = getCatalog("popular", page)

    override suspend fun getLatestMangaList(page: Int): MangasPage = getCatalog("updated", page)

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage = getCatalog("popular", page, query, filters)

    private suspend fun getCatalog(sort: String, page: Int, query: String? = null, filters: FilterList? = null): MangasPage {
        var sortBy = sort
        val url = baseUrl.toHttpUrl().newBuilder().apply {
            addPathSegments("api/catalog")

            filters?.forEach { filter ->
                when (filter) {
                    is SortFilter -> filter.selected?.let { sortBy = it }
                    is GenresFilter -> {
                        filter.included?.forEach { addQueryParameter("genre", it) }
                        filter.excluded?.forEach { addQueryParameter("exclude_genre", it) }
                    }
                    is TagsFilter -> {
                        filter.included?.forEach { addQueryParameter("tag", it) }
                        filter.excluded?.forEach { addQueryParameter("exclude_tag", it) }
                    }
                    is TypeFilter -> {
                        filter.included?.forEach { addQueryParameter("type", it) }
                        filter.excluded?.forEach { addQueryParameter("exclude_type", it) }
                    }
                    is StatusFilter -> {
                        filter.included?.forEach { addQueryParameter("status", it) }
                        filter.excluded?.forEach { addQueryParameter("exclude_status", it) }
                    }
                    is ContentRatingFilter -> filter.selected?.forEach { addQueryParameter("content_rating", it) }
                    else -> {}
                }
            }

            if (!query.isNullOrBlank()) addQueryParameter("q", query)
            addQueryParameter("sort", sortBy)
            addQueryParameter("page", page.toString())
            addQueryParameter("limit", CATALOG_PAGINATION.toString())
        }.build()

        val response = client.get(url, apiHeaders, Fetch.XHR).parseAs<CatalogResponse>()

        val manga = response.items.map { it.toSManga() }
        val hasNextPage = CATALOG_PAGINATION * page < response.total

        return MangasPage(manga, hasNextPage)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host == baseUrl.toHttpUrl().host && url.pathSegments[0] == "title" && url.pathSegments[1].length > 1) {
            val tmpManga = SManga(url.pathSegments[1], "Title")
            return getMangaUpdate(tmpManga, emptyList(), fetchDetails = true, fetchChapters = false).manga()
        }
        return null
    }

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/title/${manga.url}"

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl/title/${chapter.memo["slug"]!!.string}/chapter-${chapter.url.replace(".","-")}"

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate = SMangaUpdate(
        manga = {
            if (fetchDetails) {
                val url = "$baseUrl/api/titles/${manga.url}"
                client.get(url, apiHeaders, Fetch.XHR).parseAs<FullManga>().toSManga()
            } else {
                manga
            }
        },
        chapters = {
            if (fetchChapters) {
                val fetchedChapters = mutableListOf<SChapter>()
                val chaptersUrl = "$baseUrl/api/titles/${manga.url}/chapters?page=1&sort=desc&perpage=$PAGES_PAGINATION"
                val data = client.get(chaptersUrl, apiHeaders, Fetch.XHR).parseAs<ChaptersResponse>()
                fetchedChapters.addAll(data.items.map { it.toSChapter(manga.url) })

                if (data.pages > 1) {
                    val extra = coroutineScope {
                        (2..data.pages).map { page ->
                            async {
                                val url = "$baseUrl/api/titles/${manga.url}/chapters?page=$page&sort=desc&perpage=$PAGES_PAGINATION"
                                client.get(url, apiHeaders, Fetch.XHR).parseAs<ChaptersResponse>().items
                            }
                        }.awaitAll()
                    }.flatten().map { it.toSChapter(manga.url) }

                    fetchedChapters.addAll(extra)
                }

                fetchedChapters
            } else {
                chapters
            }
        },
    )

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val url = "$baseUrl/api/titles/${chapter.memo["slug"]!!.string}/chapters/${chapter.url}"
        val data = client.get(url, apiHeaders, Fetch.XHR).parseAs<PagesResponse>()

        return data.pages.map { page ->
            Page(page.index, imageUrl = page.url)
        }
    }

    override val supportsFilterFetching: Boolean = true

    override suspend fun fetchFilterData(): JsonElement {
        val document = client.get("$baseUrl/catalog", Fetch.DOCUMENT).asJsoup()
        val script = document.selectFirst("script#catalog-data")?.data()
            ?: throw Exception("Не знайдено дані про жанри та теги")
        val data = script.trim().parseAs<CatalogData>()

        return FiltersDto(
            genres = data.genres.map { it.name to it.slug },
            tags = data.tags.map { it.name to it.slug },
        ).toJsonElement()
    }

    override fun getFilterList(data: JsonElement?): FilterList {
        val filters = mutableListOf<Filter<*>>()

        filters.add(SortFilter())
        data?.parseAs<FiltersDto>()?.let {
            if (it.genres.isNotEmpty()) filters.add(GenresFilter(it.genres))
            if (it.tags.isNotEmpty()) filters.add(TagsFilter(it.tags))
        }
        filters.addAll(
            listOf(
                TypeFilter(),
                StatusFilter(),
                ContentRatingFilter(),
            ),
        )
        return FilterList(filters)
    }

    companion object {
        private const val CATALOG_PAGINATION = 24
        private const val PAGES_PAGINATION = 100
    }
}
