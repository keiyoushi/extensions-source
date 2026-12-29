package eu.kanade.tachiyomi.extension.en.multporn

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
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

@Source
abstract class Multporn : KeiSource() {

    // Popular

    private suspend fun fetchPopularManga(page: Int, filters: FilterList): MangasPage {
        val url = "$baseUrl/best".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())

        filters.forEach {
            when (it) {
                is SortBySelectFilter -> url.addQueryParameter("sort_by", it.selected.uri)
                is SortOrderSelectFilter -> url.addQueryParameter("sort_order", it.selected.uri)
                is PopularTypeSelectFilter -> url.addQueryParameter("type", it.selected.uri)
                else -> { }
            }
        }

        return fetchMangaList(url.build())
    }

    override suspend fun getPopularMangaList(page: Int) = fetchPopularManga(page - 1, getMultpornFilterList(POPULAR_DEFAULT_SORT_BY_FILTER_STATE))

    // Latest

    private suspend fun fetchLatestManga(page: Int, filters: FilterList): MangasPage {
        val url = "$baseUrl/new".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())

        filters.forEach {
            when (it) {
                is SortBySelectFilter -> url.addQueryParameter("sort_by", it.selected.uri)
                is SortOrderSelectFilter -> url.addQueryParameter("sort_order", it.selected.uri)
                is LatestTypeSelectFilter -> url.addQueryParameter("type", it.selected.uri)
                else -> { }
            }
        }

        return fetchMangaList(url.build())
    }

    override suspend fun getLatestMangaList(page: Int) = fetchLatestManga(page - 1, getMultpornFilterList(LATEST_DEFAULT_SORT_BY_FILTER_STATE))

    // Search

    private suspend fun fetchSearchManga(page: Int, query: String, filters: FilterList): MangasPage {
        val url = "$baseUrl/search".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())
            .addQueryParameter("search", query)
            .addQueryParameter("i_type", "2")

        filters.forEach {
            when (it) {
                is SearchTypeSelectFilter -> url.addQueryParameter("node_type", it.selected.uri)
                else -> { }
            }
        }

        return fetchMangaList(url.build())
    }

    private suspend fun fetchTextSearchFilters(page: Int, filters: List<TextSearchFilter>): MangasPage {
        val pages = coroutineScope {
            filters.flatMap {
                it.stateURIs.map { queryURI ->
                    async {
                        val response = client.get("$baseUrl/${it.uri}/$queryURI?page=0,$page", Fetch.DOCUMENT, ensureSuccess = false)
                        if (response.code != 200) {
                            response.close()
                            return@async null
                        }

                        val document = response.asJsoup()
                        val mangas = document.select("#content .col-1:contains(Views:),.col-2:contains(Views:)")
                            .map { element -> popularMangaFromElement(element) }
                        val hasNextPage = document.selectFirst(popularMangaNextPageSelector) != null

                        MangasPage(mangas, hasNextPage)
                    }
                }
            }.awaitAll().filterNotNull()
        }

        return MangasPage(
            pages.flatMap { it.mangas }.distinctBy { it.url },
            pages.any { it.hasNextPage },
        )
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val sortByFilterType = filters.firstInstanceOrNull<SortBySelectFilter>()?.requestType ?: POPULAR_REQUEST_TYPE
        val textSearchFilters = filters.filterIsInstance<TextSearchFilter>().filter { it.state.isNotBlank() }

        return when {
            textSearchFilters.isNotEmpty() -> fetchTextSearchFilters(page - 1, textSearchFilters)
            query.isNotEmpty() || sortByFilterType == SEARCH_REQUEST_TYPE -> fetchSearchManga(page - 1, query, filters)
            sortByFilterType == LATEST_REQUEST_TYPE -> fetchLatestManga(page - 1, filters)
            else -> fetchPopularManga(page - 1, filters)
        }
    }

    private suspend fun fetchMangaList(url: HttpUrl): MangasPage {
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        val mangas = document.select(popularMangaSelector).map { popularMangaFromElement(it) }
        val hasNextPage = document.selectFirst(popularMangaNextPageSelector) != null
        return MangasPage(mangas, hasNextPage)
    }

    // Details

    private fun parseUnlabelledAuthorNames(document: Document): List<String> = listOf(
        "field-name-field-author",
        "field-name-field-authors-gr",
        "field-name-field-img-group",
        "field-name-field-hentai-img-group",
        "field-name-field-rule-63-section",
    ).flatMap { document.select(".$it a").map { a -> a.text() } }

    private fun mangaDetailsParse(manga: SManga, document: Document): SManga = manga.apply {
        title = document.select("h1#page-title").text()

        val infoMap = listOf(
            "Section",
            "Characters",
            "Tags",
            "Author",
        ).associateWith {
            document.select(".field:has(.field-label:contains($it:)) .links a").map { t -> t.text() }
        }

        artist = (infoMap.getValue("Author") + parseUnlabelledAuthorNames(document))
            .distinct().joinToString()
        author = artist

        genres = listOf("Tags", "Section", "Characters")
            .flatMap { infoMap.getValue(it) }.distinct()

        status = infoMap["Section"]?.firstOrNull { it == "Ongoings" }?.let { SManga.Status.ONGOING } ?: SManga.Status.COMPLETED

        val pageCount = parsePages(document).size

        description = null
        extraInfo = listOf(
            SManga.ExtraInfo("Section", infoMap.getValue("Section")),
            SManga.ExtraInfo("Characters", infoMap.getValue("Characters")),
            SManga.ExtraInfo("Pages", pageCount.toString()),
        )
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate = SMangaUpdate(
        manga = {
            if (fetchDetails) {
                mangaDetailsParse(manga, client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup())
            } else {
                manga
            }
        },
        chapters = {
            listOf(
                SChapter(
                    url = manga.url,
                    name = "Chapter",
                    number = 1.0,
                ),
            )
        },
    )

    // Pages

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        return parsePages(document).mapIndexed { i, image -> Page(i, imageUrl = image.original) }
    }

    private fun parsePages(document: Document): List<GalleryPage> = document.selectFirst(".multread-gallery")!!
        .attr("data-pages").parseAs()

    // Selectors

    private val popularMangaSelector = ".masonry-item"
    private val popularMangaNextPageSelector = ".pager-next a"

    private fun popularMangaFromElement(element: Element): SManga {
        val link = element.select(".views-field-title a, .views-field-item-label h3 a").first { it.text().isNotBlank() }
        return SManga(
            url = link.absUrl("href").toHttpUrl().encodedPath,
            title = link.text(),
            thumbnailUrl = element.selectFirst(".views-field-field-preview img")?.attr("abs:src"),
        )
    }

    // Filters

    override fun getFilterList(data: JsonElement?) = getMultpornFilterList(POPULAR_DEFAULT_SORT_BY_FILTER_STATE)
}

@Serializable
private class GalleryPage(val original: String)
