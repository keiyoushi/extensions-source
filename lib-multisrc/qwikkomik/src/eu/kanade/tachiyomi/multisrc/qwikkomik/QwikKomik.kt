package eu.kanade.tachiyomi.multisrc.qwikkomik

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.get
import keiyoushi.utils.obj
import keiyoushi.utils.parseAs
import keiyoushi.utils.string
import keiyoushi.utils.toJsonElement
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

abstract class QwikKomik : KeiSource() {

    /** Route of the full list, shown when nothing is searched or filtered. */
    protected abstract val listRoute: String

    /** Types of series, as the site writes them. */
    protected abstract val types: List<String>

    /** Names and routes of the statuses, if the site lists series by status. */
    protected open val statuses: List<Pair<String, String>> = emptyList()

    /** The site's proxy for images on other hosts. */
    protected abstract val imageProxy: String

    /** First part of the address of a series of this [type]. */
    protected open fun typeRoute(type: String): String = type.lowercase()

    override suspend fun getPopularMangaList(page: Int): MangasPage = getMangaList("$baseUrl/popular".toHttpUrl(), page)

    override suspend fun getLatestMangaList(page: Int): MangasPage = getMangaList(baseUrl.toHttpUrl(), page)

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = if (query.isNotBlank()) {
            baseUrl.toHttpUrl().newBuilder().addPathSegment("search").addPathSegment(query.trim()).build()
        } else {
            val route = filters.filterIsInstance<RouteFilter>().firstNotNullOfOrNull { it.route } ?: listRoute
            "$baseUrl/$route".toHttpUrl()
        }
        return getMangaList(url, page)
    }

    private suspend fun getMangaList(url: HttpUrl, page: Int): MangasPage {
        val results = loadPage(url.newBuilder().addQueryParameter("page", page.toString()).build())

        val paginated = results.firstOrNull { it is JsonObject && "totalPages" in it }?.parseAs<SeriesPageDto>()
        if (paginated != null) return MangasPage(paginated.items.toSMangaList(), page < paginated.totalPages)

        // The other lists get pages 1 to N at once. The app drops the series it already has; skipping them here would lose
        // some, since the site caches each page apart and page 2 may not start with page 1
        val series = results.filterIsInstance<JsonArray>().flatten().map { it["komik"] ?: it }.filter { "slug" in it.obj }
        return MangasPage(series.map { it.parseAs<SeriesDto>() }.toSMangaList(), series.size >= page * PAGE_SIZE)
    }

    private fun List<SeriesDto>.toSMangaList() = filter { it.slug.isNotEmpty() }.map { series ->
        series.toSManga("${typeRoute(series.type)}/${series.slug}", imageProxy).apply { memo = series.newestChapters() }
    }

    // The site's own router gets the data of a page there
    private suspend fun loadPage(url: HttpUrl): Collection<JsonElement> = client
        .get(url.newBuilder().addPathSegment("q-data.json").build(), Fetch.XHR)
        .parseAs<QwikDataDto>()
        .loaderResults()

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/${manga.url}/"

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        // Some slugs hold percent-encoded letters
        val (type, slug) = url.encodedPathSegments.takeIf { it.size > 1 } ?: return null
        if (slug.isEmpty() || types.none { typeRoute(it) == type }) return null
        return getMangaUpdate(SManga(url = "$type/$slug", title = ""), emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val series = loadPage(getMangaUrl(manga).toHttpUrl()).first { it is JsonObject && "slug" in it }.parseAs<SeriesDto>()
        return SMangaUpdate(
            manga = series.toSManga(manga.url, imageProxy).apply { memo = manga.memo },
            // The site caches series pages for a day or two, so they can lack the chapters its home page already lists
            chapters = series.toSChapters(manga),
        )
    }

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl/${chapter.url}/"

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val series = loadPage(getChapterUrl(chapter).toHttpUrl()).firstNotNullOf { (it as? JsonObject)?.get("data") }
        return series["chapters"][0]["images"]!!.obj.values.mapIndexed { index, image ->
            Page(index, imageUrl = image["src"]!!.string.proxied(imageProxy))
        }
    }

    override val supportsFilterFetching get() = true

    override suspend fun fetchFilterData(): JsonElement = loadPage("$baseUrl/tax/genre".toHttpUrl())
        .filterIsInstance<JsonArray>()
        .flatten()
        .filter { "slug" in it.obj }
        .map { it["name"]!!.string to "tax/genre/${it["slug"]!!.string}" }
        .toJsonElement()

    override fun getFilterList(data: JsonElement?) = FilterList(
        listOfNotNull(
            Filter.Header("Ignored by text search. Only the first one set is used."),
            data?.let { RouteFilter("Genre", it.parseAs()) },
            RouteFilter("Type", types.map { it to "type/${it.lowercase()}" }),
            statuses.takeIf { it.isNotEmpty() }?.let { RouteFilter("Status", it) },
        ),
    )

    private companion object {
        const val PAGE_SIZE = 18
    }
}
