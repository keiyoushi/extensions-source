package eu.kanade.tachiyomi.multisrc.madara

import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.head
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.SManga
import keiyoushi.utils.asJsoup
import keiyoushi.utils.firstInstanceOrNull
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Response
import org.jsoup.nodes.Document
import org.jsoup.parser.Parser

private const val PAGE_SIZE = 25
private val RESULT_COUNT_REGEX = Regex("""\d[\d,.]*""")
private val POSTS_PER_PAGE_REGEX = Regex(""""posts_per_page":(\d+)""")

abstract class MadaraNoAjax : MadaraBase() {
    override suspend fun getPopularMangaList(page: Int) = archivePage(page, "views", archivePath())
    override suspend fun getLatestMangaList(page: Int) = archivePage(page, "latest", archivePath())

    override fun getFilterList(data: JsonElement?): FilterList {
        val genres = data.genreRoutes()
        return FilterList(
            buildList {
                add(SortFilter(intl["order_by_filter_title"], orderByFilterOptions))
                if (genres.isNotEmpty()) add(SingleGenreFilter(intl["genre_filter_title"], intl["adult_content_filter_all"], genres))
            },
        )
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val genre = filters.firstInstanceOrNull<SingleGenreFilter>()?.route()
        val sort = filters.firstInstanceOrNull<SortFilter>()?.key().orEmpty()
        if (genre != null) return archivePage(page, sort, genre.path, query)
        return if (query.isBlank()) archivePage(page, sort, archivePath()) else htmlSearch(page, query)
    }

    protected open fun nextPageSelector() = "div.nav-previous, a.nextpostslink, #navigation-ajax"
    protected open fun hasNextPage(document: Document, page: Int) = document.selectFirst(nextPageSelector()) != null

    /** For sites whose load-more button stays on the last page */
    protected fun hasNextPageByTotal(document: Document, page: Int): Boolean {
        val total = document.selectFirst(".c-blog__heading .h4")?.text()?.let(RESULT_COUNT_REGEX::find)?.value?.filter(Char::isDigit)?.toIntOrNull()
        val perPage = document.selectFirst("script:containsData(posts_per_page)")?.data()?.let(POSTS_PER_PAGE_REGEX::find)?.groupValues?.get(1)?.toIntOrNull()
        return total != null && perPage != null && page * perPage < total
    }

    protected open val orderQueryParameter = "m_orderby"
    protected open val searchQueryParameter = "s"
    protected open val supportsSearchPaging = true

    protected open fun archiveUrlBuilder(page: Int, order: String, path: String, query: String) = baseUrl.toHttpUrl().resolve(path)!!.newBuilder().apply {
        if (page > 1) addPathSegments("page/$page/")
        if (order.isNotBlank()) addQueryParameter(orderQueryParameter, order)
        if (query.isNotBlank()) addQueryParameter(searchQueryParameter, query)
    }

    protected open suspend fun archivePage(page: Int, order: String, path: String = "/$mangaSubString/", query: String = ""): MangasPage {
        val document = client.get(archiveUrlBuilder(page, order, path, query).build(), Fetch.DOCUMENT).asJsoup()
        return MangasPage(parseArchive(document), hasNextPage(document, page))
    }

    protected open fun searchUrlBuilder(page: Int, query: String): HttpUrl.Builder = baseUrl.toHttpUrl().newBuilder().apply {
        if (page > 1) addPathSegments("page/$page/")
        addQueryParameter(searchQueryParameter, query)
        addQueryParameter("post_type", "wp-manga")
    }

    private suspend fun htmlSearch(page: Int, query: String): MangasPage {
        val document = client.get(searchUrlBuilder(page, query).build(), Fetch.DOCUMENT).asJsoup()
        val hasNextPage = supportsSearchPaging && hasNextPage(document, page)

        val archiveMangas = parseArchive(document)
        if (archiveMangas.isNotEmpty()) return MangasPage(archiveMangas, hasNextPage)

        val cards = parseSearchCards(document)
        if (!supportsPostId) return MangasPage(cards.map { it.toSManga(it.path) }, hasNextPage)

        val ids = rssIds(query, cards.map(SearchCard::path))
        return MangasPage(
            cards.mapNotNull { card ->
                (ids[card.path] ?: resolvePostId(baseUrl.toHttpUrl().resolve(card.path)!!))?.let { card.toSManga(it) }
            },
            hasNextPage,
        )
    }

    private fun SearchCard.toSManga(url: String) = SManga(
        url = url,
        title = title,
        thumbnailUrl = thumbnail,
        memo = mangaMemo(path, emptyList()),
    )

    private suspend fun rssIds(query: String, needed: List<String>): Map<String, String> {
        val values = mutableMapOf<String, String>()
        for (page in 1..20) {
            val url = baseUrl.toHttpUrl().newBuilder()
                .addPathSegment("feed")
                .addQueryParameter("post_type", "wp-manga")
                .addQueryParameter("s", query)
                // Feeds sort by date by default, the search page by relevance
                .addQueryParameter("orderby", "relevance")
                .addQueryParameter("paged", page.toString())
                .build()
            val feed = runCatching { parseRss(client.get(url, Fetch.XHR)) }.getOrElse { break }
            feed.forEach { (id, card) -> values[card.path] = id }
            if (needed.all(values::containsKey) || feed.isEmpty()) break
        }
        return values
    }

    private fun parseRss(response: Response): Map<String, SearchCard> {
        val document = response.asJsoup(Parser.xmlParser())
        return document.select("item").mapNotNull { item ->
            val link = item.selectFirst("link")?.text()?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            val id = item.selectFirst("guid")?.text()?.toHttpUrlOrNull()?.queryParameter("p") ?: return@mapNotNull null
            id to SearchCard(item.selectFirst("title")!!.text(), link.toHttpUrl().encodedPath, item.selectFirst("media|content")?.attr("url"))
        }.toMap()
    }

    private suspend fun resolvePostId(url: HttpUrl): String? {
        client.head(url, ensureSuccess = false).use { response ->
            response.headers.values("Link").firstNotNullOfOrNull { it.shortlinkId() }?.let { return it }
        }
        return client.get(url, Fetch.DOCUMENT).asJsoup().mangaId()
    }

    override suspend fun getRelatedMangaList(id: String, genres: List<GenreRoute>): List<SManga> = coroutineScope {
        val lists = genres.map { genre -> async { archivePage(1, "", genre.path).mangas } }.awaitAll()
        lists.flatten().filterNot { it.url == id }.withIndex().groupBy { it.value.url }.values.sortedWith(compareByDescending<List<IndexedValue<SManga>>> { it.size }.thenBy { it.minOf(IndexedValue<SManga>::index) }).map { it.first().value }.take(PAGE_SIZE)
    }

    private fun String.shortlinkId(): String? {
        if (!contains("rel=shortlink", ignoreCase = true) && !contains("rel=\"shortlink\"", ignoreCase = true)) return null
        return substringAfter('<', "").substringBefore('>', "").toHttpUrlOrNull()?.queryParameter("p")
    }
}
