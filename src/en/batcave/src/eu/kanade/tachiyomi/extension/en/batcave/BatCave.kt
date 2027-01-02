package eu.kanade.tachiyomi.extension.en.batcave

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.get
import keiyoushi.utils.getPreferences
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.toJsonString
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

@Source
abstract class BatCave : KeiSource() {

    private val apiUrl get() = baseUrl.replace("://", "://api.")

    override fun OkHttpClient.Builder.configureClient() = rateLimit(3) { it.host == apiUrl.toHttpUrl().host }

    private val api by lazy {
        // Drop the fixed device of versions up to 1.6.20, so it gets a fresh one
        AppApi(client, headers, apiUrl, getPreferences { edit().remove("app_device").apply() })
    }

    private suspend inline fun <reified P, reified T> call(route: String, payload: P): T = api.post(route, payload.toJsonString()).parseAs<ApiResponse<T>>().data

    override suspend fun getPopularMangaList(page: Int): MangasPage = listing(page, SortFilter())

    override suspend fun getLatestMangaList(page: Int): MangasPage = listing(page, SortFilter(SortFilter.UPDATED))

    private suspend fun listing(page: Int, sort: SortFilter): MangasPage {
        val comics = catalog(page, FilterList(sort))
        if (page == 1 && !comics.hasNextPage) throw Exception(PLACEHOLDERS)
        return comics
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        if (query.isNotBlank()) {
            val results = call<_, ComicList>("search", SearchRequest(query, page, PAGE_SIZE))
            // Real results have no limit
            if (results.limit == PAGE_SIZE) throw Exception(PLACEHOLDERS)
            return results.toMangasPage()
        }
        return catalog(page, filters)
    }

    private suspend fun catalog(page: Int, filters: FilterList): MangasPage = call<_, ComicList>("catalog", filters.toCatalogRequest(page, PAGE_SIZE)).toMangasPage()

    private fun ComicList.toMangasPage(): MangasPage {
        // Past the request limit every list is the same 4 or 5 newest comics
        if (limit != null && limit < MIN_PAGE_SIZE) throw Exception(LIMIT_REACHED)
        return MangasPage(items.map { it.toSManga() }, hasMore)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val comicId = COMIC_PATH.matchEntire(url.encodedPath)?.groupValues?.get(1) ?: return null
        return details(comicId.toInt()).apply { initialized = true }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val comicId = getMangaUrl(manga).toHttpUrl().comicId()
        return SMangaUpdate(
            manga = { if (fetchDetails) details(comicId) else manga },
            chapters = { if (fetchChapters) call<_, ChapterList>("title/chapters", ComicRequest(comicId)).toSChapters(comicId) else chapters },
        )
    }

    private suspend fun details(comicId: Int): SManga = call<_, ComicDetails>("title", ComicRequest(comicId)).toSManga()

    private fun HttpUrl.comicId(): Int = pathSegments[0].substringBefore("-").toInt()

    override val supportsRelatedMangas get() = true

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> = manga.memo[SIMILAR_COMICS]
        ?.parseAs<List<Comic>>()?.map { it.toSManga() }.orEmpty()

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val (comicId, chapterId) = getChapterUrl(chapter).toHttpUrl().pathSegments.drop(1).map { it.toInt() }
        // A device that hasn't opened a comic lately gets covers of other comics as pages after 20 chapters
        api.post("title", ComicRequest(comicId).toJsonString())
        val reader = call<_, ReaderData>("reader/chapter", ReaderRequest(comicId, chapterId))
        // Covers
        if (reader.pages.any { it.startsWith("$baseUrl/uploads/posts/") }) throw Exception(LIMIT_REACHED)
        if (reader.prefetchHint == null) throw Exception(PLACEHOLDERS)
        return reader.pages.mapIndexed { index, url -> Page(index, imageUrl = url) }
    }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement = call<_, FilterData>("filters", emptyMap<String, String>()).toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList {
        val fetched = data?.parseAs<FilterData>()
        return FilterList(
            listOfNotNull(
                Filter.Header("Filters don't work with text search"),
                Filter.Separator(),
                SortFilter(),
                StatusFilter(),
                YearFilter(),
                WriterFilter(),
                ArtistFilter(),
                PublisherText(),
                fetched?.let { PublisherFilter(it.publishers) },
                fetched?.let { GenreFilter(it.genres) },
                fetched?.let { AgeRatingFilter(it.ageRatings) },
            ),
        )
    }

    companion object {
        private val COMIC_PATH = Regex("""/(?:reader/)?(\d+)(?:/\d+|-.+\.html)""")
        private const val PAGE_SIZE = 24
        private const val PLACEHOLDERS = "BatCave sent placeholders, check for an extension update"

        // Some IPs get 12 comics a page
        private const val MIN_PAGE_SIZE = 12
    }
}
