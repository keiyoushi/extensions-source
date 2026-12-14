package eu.kanade.tachiyomi.multisrc.gigaviewer

import android.util.Base64
import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.post
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.GraphQLErrorInterceptor
import keiyoushi.utils.asJsoup
import keiyoushi.utils.firstInstance
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.graphQLBody
import keiyoushi.utils.parseAs
import keiyoushi.utils.parseGraphQLAs
import keiyoushi.utils.string
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient

// GigaViewer Sources: https://hatena.co.jp/solutions/gigaviewer
abstract class GigaViewer :
    KeiSource(),
    ConfigurableSource {

    protected open val apiUrl get() = "$baseUrl/graphql"
    protected open val preferences by getPreferencesLazy()

    override fun OkHttpClient.Builder.configureClient() = apply {
        addInterceptor(ImageInterceptor())
        addInterceptor(GraphQLErrorInterceptor())
    }

    /**
     * Series lists shown in popular ordered by their likes, and in latest ordered by their newest episode.
     *
     * GigaViewer sites sort their series into lists called serial groups, and each entry here is the database id of one of them.
     *
     * To find the id of a group:
     * 1. Open an episode of a series from that list and take the `data-giga_series` value from the document.
     * 2. Send this query, then pick the group by its name from the response:
     * ```
     * curl https://<site>/graphql -H "Content-Type: application/json" -d '{"query": "{ series(databaseId: \"<data-giga_series>\") { serialGroups { databaseId name } } }"}'
     * ```
     *
     * Genres can also be used:
     * list them with `-d '{"query": "{ genres { id name } }"}'` and decode the `id` from base64, which gives `Genre:<databaseId>`.
     */
    protected open val seriesListIds: List<String> = emptyList()

    /** Magazines on the site, each of which can be listed as a collection like a series list. */
    protected open val magazines: List<Magazine> = emptyList()

    // Sites without likes shows 0 for every series, so they keep the order of their lists
    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val mangas = fetchSeriesList(seriesListIds)
            .sortedByDescending { it.likeCount }
            .mapNotNull { it.toSManga() }
        return MangasPage(mangas, false)
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val mangas = fetchSeriesList(seriesListIds)
            .sortedByDescending { it.latestPublishedAt }
            .mapNotNull { it.toSManga() }
        return MangasPage(mangas, false)
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        if (query.isNotBlank()) {
            val mangas = client.post(apiUrl, Fetch.XHR, body = graphQLBody(SEARCH_QUERY, variables = SearchVariables(query)))
                .parseGraphQLAs<SearchResponse>().searchSeries.edges
                .map { it.node }
                .sortedBy { it.isVolumeOnly }
                .mapNotNull { it.toSManga() }
            return MangasPage(mangas, false)
        }

        val filter = filters.firstInstance<CollectionFilter>()
        // Magazines are collections too, but their chapters come from the issue endpoint.
        val mangas = if (filter.isMagazineList()) fetchMagazineListings() else fetchCollection(filter.value)
        return MangasPage(mangas, false)
    }

    /** Whether the selected option lists magazines instead of a series list. */
    private fun CollectionFilter.isMagazineList(): Boolean = magazines.isNotEmpty() &&
        value.isNotEmpty() &&
        value.all { id -> magazines.any { it.url == id } }

    protected open suspend fun fetchCollection(ids: List<String>): List<SManga> = fetchSeriesList(ids).mapNotNull { it.toSManga() }

    protected open suspend fun fetchSeriesList(ids: List<String>): List<SeriesListItem> {
        val variables = ids.withIndex().associate { (i, id) ->
            val nodeId = if (':' in id) id else "SerialGroup:$id"
            "id$i" to Base64.encodeToString(nodeId.encodeToByteArray(), Base64.NO_WRAP)
        }

        return client.post(apiUrl, Fetch.XHR, body = graphQLBody(seriesListQuery(variables.keys), variables = variables))
            .parseGraphQLAs<Map<String, SeriesListNode>>()
            .values
            .flatMap { node -> node.series.edges.map { it.node } }
            .distinctBy { it.databaseId }
    }

    /**
     * Sets the url of an entry from a website list. These lists only link to an episode,
     * but a series thumbnail has the series id at the start of its file name.
     * Thumbnails from `cdn-scissors.gigaviewer.com` contain that url as their last path segment.
     * Without a series thumbnail, the episode path is used instead and [getMangaUpdate] looks up its series.
     */
    protected fun SManga.setSeriesUrl(episodeUrl: String, thumbnailUrl: String?) {
        val path = episodeUrl.toHttpUrl().encodedPath
        val thumbnail = thumbnailUrl?.toHttpUrlOrNull()?.let { it.pathSegments.last().toHttpUrlOrNull() ?: it }
        val seriesId = thumbnail?.pathSegments?.takeLast(2)
            ?.takeIf { it.first().startsWith("series-") }
            ?.last()?.substringBefore("-")
        url = seriesId ?: path
        memo = buildJsonObject {
            put("path", path)
        }
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        if (url.pathSegments.first() == "magazine") return magazineByIssueUrl(url)
        if (url.pathSegments.first() !in listOf("episode", "volume")) return null
        return fetchSeries(fetchSeriesId(url.toString())).toSManga()
    }

    private suspend fun magazineByIssueUrl(url: HttpUrl): SManga? {
        if (magazines.isEmpty()) return null
        val aggregateId = client.get(url, Fetch.DOCUMENT).asJsoup()
            .selectFirst(".js-readable-products-pagination")?.attr("data-aggregate-id")
            ?: return null
        val magazine = magazines.firstOrNull { it.databaseId == aggregateId } ?: return null
        return magazine.toSManga(url.encodedPath)
    }

    override fun getMangaUrl(manga: SManga): String = baseUrl + manga.memo["path"]!!.string

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val magazine = magazines.firstOrNull { it.url == manga.url }
        if (magazine != null) return magazineUpdate(manga, magazine, chapters, fetchDetails, fetchChapters)

        val seriesId = if (manga.url.startsWith("/")) fetchSeriesId(baseUrl + manga.url) else manga.url // for old url compatibility
        val series = fetchSeries(seriesId)

        return SMangaUpdate(
            manga = { series.toSManga() },
            chapters = {
                if (fetchChapters) {
                    val hideLocked = preferences.getBoolean(HIDE_LOCKED_PREF_KEY, false)
                    val hideUnavailable = preferences.getBoolean(HIDE_UNAVAILABLE_PREF_KEY, false)
                    val products = coroutineScope {
                        val episodes = async { fetchReadableProducts(seriesId, "episode", series.episodes.totalCount) }
                        val volumes = async { fetchReadableProducts(seriesId, "volume", series.volumes.totalCount) }
                        episodes.await() + volumes.await()
                    }
                    products
                        .filterNot { (hideLocked && it.isLocked) || (hideUnavailable && it.isUnavailable()) }
                        .map { it.toSChapter(it.isUnavailable()) }
                } else {
                    chapters
                }
            },
        )
    }

    private fun magazineUpdate(
        manga: SManga,
        magazine: Magazine,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ) = SMangaUpdate(
        manga = {
            if (fetchDetails) {
                val newest = fetchNewestIssue(magazine)
                newest?.let { magazine.toSManga("/magazine/${it.readableProductId}", it.thumbnailUri) } ?: manga
            } else {
                manga
            }
        },
        chapters = {
            if (fetchChapters) {
                fetchMagazineIssues(magazine.databaseId)
                    // Back issues are sold one by one, so there can be hundreds of locked ones.
                    .filterNot { it.isLocked || it.isUnavailable() }
                    .map { it.toSChapter(it.isUnavailable(), titlePrefix = magazine.title) }
            } else {
                chapters
            }
        },
    )

    /** Fetches pages concurrently because an archive can hold hundreds of issues. */
    private suspend fun fetchMagazineIssues(aggregateId: String): List<ReadableProduct> = coroutineScope {
        // The page size isn't in the response, and it differs between types.
        val issues = fetchReadableProductsPage(aggregateId, "magazine", 0).toMutableList()
        val pageSize = issues.size
        while (pageSize > 0) {
            val offsets = (0 until MAGAZINE_PAGE_CONCURRENCY).map { issues.size + it * pageSize }
            val pages = offsets
                .map { offset -> async { fetchReadableProductsPage(aggregateId, "magazine", offset) } }
                .awaitAll()
            // The first short page ends the archive.
            val last = pages.indexOfFirst { it.size < pageSize }
            pages.take(if (last < 0) pages.size else last + 1).forEach { issues += it }
            if (last >= 0) break
        }
        issues
    }

    /** Lists each magazine with its newest issue as the cover. */
    private suspend fun fetchMagazineListings(): List<SManga> = magazines.mapNotNull { magazine ->
        val newest = fetchNewestIssue(magazine) ?: return@mapNotNull null
        magazine.toSManga("/magazine/${newest.readableProductId}", newest.thumbnailUri)
    }

    private suspend fun fetchNewestIssue(magazine: Magazine): ReadableProduct? = fetchReadableProducts(magazine.databaseId, "magazine", count = 1).firstOrNull()

    private suspend fun fetchSeriesId(url: String): String = client.get(url, Fetch.DOCUMENT).asJsoup().selectFirst("script.js-valve")!!.attr("data-giga_series")

    private suspend fun fetchSeries(id: String): SeriesDetails = client.post(apiUrl, Fetch.XHR, body = graphQLBody(SERIES_QUERY, variables = SeriesVariables(id))).parseGraphQLAs<SeriesResponse>().series

    private suspend fun fetchReadableProducts(aggregateId: String, type: String, count: Int): List<ReadableProduct> {
        val products = mutableListOf<ReadableProduct>()
        while (products.size < count) {
            val page = fetchReadableProductsPage(aggregateId, type, products.size)
            if (page.isEmpty()) break
            products += page
        }
        return products
    }

    private suspend fun fetchReadableProductsPage(aggregateId: String, type: String, offset: Int): List<ReadableProduct> {
        val url = "$baseUrl/api/viewer/pagination_readable_products".toHttpUrl().newBuilder()
            .addQueryParameter("type", type)
            .addQueryParameter("aggregate_id", aggregateId)
            .addQueryParameter("sort_order", "desc")
            .addQueryParameter("offset", offset.toString())
            .build()
        return client.get(url, Fetch.XHR).parseAs<List<ReadableProduct>>()
    }

    /** Whether a chapter can't be read at all. It then gets a 🔒 and "Hide Unavailable Chapters" removes it. */
    protected open fun ReadableProduct.isUnavailable(): Boolean = purchaseInfo.unavailable

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl/${chapter.memo["type"]!!.string}/${chapter.url}"

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val pageStructure = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
            .selectFirst("script#episode-json")!!.attr("data-value")
            .parseAs<ViewerDto>().readableProduct.pageStructure
            ?: return emptyList()

        val isScrambled = pageStructure.choJuGiga == "baku"
        // Publisher layouts use page types other than "main".
        val isMagazine = chapter.memo["type"]?.string == "magazine"
        return pageStructure.pages
            .filter { it.src != null && (isMagazine || it.type == "main") }
            .mapIndexed { i, page ->
                val src = page.src!!
                Page(i, imageUrl = if (isScrambled) "$src#scramble" else src)
            }
    }

    override fun getFilterList(data: JsonElement?): FilterList {
        val options = getFilterOptions()
        return if (options.isNotEmpty()) {
            FilterList(CollectionFilter(options))
        } else {
            FilterList()
        }
    }

    /**
     * Filter options, each a label and the series lists it shows.
     * The ids are found as described in [seriesListIds].
     */
    protected open fun getFilterOptions(): List<Pair<String, List<String>>> = emptyList()

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        SwitchPreferenceCompat(screen.context).apply {
            key = HIDE_LOCKED_PREF_KEY
            title = "Hide Paid Chapters"
            setDefaultValue(false)
        }.also(screen::addPreference)

        SwitchPreferenceCompat(screen.context).apply {
            key = HIDE_UNAVAILABLE_PREF_KEY
            title = "Hide Unavailable Chapters"
            setDefaultValue(false)
        }.also(screen::addPreference)
    }

    companion object {
        private const val HIDE_LOCKED_PREF_KEY = "hide_locked"
        private const val HIDE_UNAVAILABLE_PREF_KEY = "hide_unavailable"

        private const val MAGAZINE_PAGE_CONCURRENCY = 5
    }
}

/** A magazine identified by the `data-aggregate-id` shared by its issue pages. */
class Magazine(
    val databaseId: String,
    val title: String,
) {
    val url: String
        get() = "/magazine/$databaseId"

    /** [path] is the newest issue's path; magazines have no series page. */
    fun toSManga(path: String, thumbnail: String? = null) = SManga(
        url = url,
        title = title,
        thumbnailUrl = thumbnail,
        memo = buildJsonObject {
            put("path", path)
        },
    )
}
