package eu.kanade.tachiyomi.extension.es.lectormonline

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
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

@Source
abstract class MangoLibreria : KeiSource() {

    override suspend fun getPopularMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList(SortFilter(SortFilter.POPULAR)))

    override suspend fun getLatestMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList(SortFilter(SortFilter.LATEST)))

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val sort = filters.firstInstance<SortFilter>()
        val genres = filters.firstInstanceOrNull<GenreFilter>()?.state.orEmpty().filter { it.state }.map { it.name }
        val url = dataUrl("$baseUrl/comics").newBuilder()
            .addQueryParameter("page", page.toString())
            .addQueryParameter("limit", "30")
            .addQueryParameter("sort", sort.sort)
            .apply {
                if (!sort.isDesc) addQueryParameter("isDesc", "false")
                if (query.isNotEmpty()) addQueryParameter("q", query)
                if (genres.isNotEmpty()) addQueryParameter("genres", genres.joinToString(","))
            }
            .build()
        val results = getData(url).parseAs<ComicsPageDto>().results
        return MangasPage(results.comics.map { it.toSManga(baseUrl) }, results.hasNextPage())
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments.getOrNull(0) != "comics") return null
        val slug = url.pathSegments.getOrNull(1)?.takeIf { it.isNotEmpty() } ?: return null
        return getComicPage("$baseUrl/comics/$slug").comic.toSManga(baseUrl).apply { initialized = true }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val comic = getComicPage(getMangaUrl(manga)).comic
        return SMangaUpdate(comic.toSManga(baseUrl), comic.toSChapterList())
    }

    override val supportsRelatedMangas get() = true

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> = getComicPage(getMangaUrl(manga)).recommendations.map { it.toSManga(baseUrl) }

    private suspend fun getComicPage(pageUrl: String): ComicPageDto = getData(dataUrl(pageUrl)).parseAs<ComicPageDto>()

    override suspend fun getPageList(chapter: SChapter): List<Page> = getData(dataUrl(getChapterUrl(chapter))).parseAs<ChapterPageDto>().toPages(baseUrl)

    override val supportsFilterFetching: Boolean get() = true

    override suspend fun fetchFilterData(): JsonElement = getData(dataUrl("$baseUrl/comics")).parseAs<ComicsPageDto>().results.genres.toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList = FilterList(
        buildList {
            add(SortFilter())
            data?.parseAs<List<String>>()?.takeIf { it.isNotEmpty() }?.let { add(GenreFilter(it)) }
        },
    )

    private fun dataUrl(pageUrl: String): HttpUrl = dataUrl(pageUrl.toHttpUrl())

    private fun dataUrl(pageUrl: HttpUrl): HttpUrl = pageUrl.newBuilder()
        .addPathSegment("__data.json")
        .addQueryParameter("x-sveltekit-invalidated", "01")
        .build()

    private suspend fun getData(url: HttpUrl): JsonElement {
        val response = client.get(url, Fetch.XHR).parseAs<SvelteDataDto>()
        // Moved chapters answer with a redirect to their current path.
        response.location?.let { return getData(dataUrl(baseUrl.toHttpUrl().resolve(it)!!)) }
        val data = response.getDataNode()
        return resolve(data, data[0])
    }

    // SvelteKit's devalue payload: object values and array items are indexes into the flat data array,
    // negative indexes stand for undefined and special numbers, ["Date", iso] for dates.
    private fun resolve(data: JsonArray, element: JsonElement): JsonElement = when {
        element is JsonArray && element.firstOrNull() == DEVALUE_DATE -> element[1]
        element is JsonArray -> JsonArray(element.map { dereference(data, it) })
        element is JsonObject -> buildJsonObject { element.forEach { (key, value) -> put(key, dereference(data, value)) } }
        else -> element
    }

    private fun dereference(data: JsonArray, reference: JsonElement): JsonElement {
        val index = (reference as JsonPrimitive).intOrNull!!
        return if (index < 0) JsonNull else resolve(data, data[index])
    }

    companion object {
        private val DEVALUE_DATE = JsonPrimitive("Date")
    }
}
