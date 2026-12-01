package eu.kanade.tachiyomi.multisrc.khotruyen

import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.source.SMangaUpdate
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.stringOrNull
import keiyoushi.utils.toJsonElement
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonElement
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Response

abstract class KhoTruyen : KeiSource() {

    protected open val contentRating: ContentRating get() = ContentRating.SAFE

    protected open val apiUrl: String
        get() = "https://api." + baseUrl.toHttpUrl().host

    private val apiHeaders: Headers
        get() = headersBuilder()
            .set("Accept", "application/json")
            .build()

    // Page images are CDN assets; only the JSON endpoints need spacing out
    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = rateLimit(5) { !it.encodedPath.startsWith("/api/assets/") }

    // ============================== Popular ==============================

    override suspend fun getPopularManga(page: Int): MangasPage = parseMangaList(client.get(storyListUrl(page, "", POPULAR_SORT), Fetch.XHR))

    // =============================== Latest ===============================

    override suspend fun getLatestUpdates(page: Int): MangasPage = parseMangaList(client.get(storyListUrl(page, "", LATEST_SORT), Fetch.XHR))

    // =============================== Search ===============================

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val sort = filters.firstInstanceOrNull<SortFilter>()?.selected ?: POPULAR_SORT
        val genres = filters.firstInstanceOrNull<GenreFilter>()?.selected.orEmpty()

        return parseMangaList(client.get(storyListUrl(page, query, sort, genres), Fetch.XHR))
    }

    private fun storyListUrl(
        page: Int,
        query: String,
        sort: String,
        genres: List<String> = emptyList(),
        perPage: Int = 20,
    ): HttpUrl = "$apiUrl/api/stories".toHttpUrl().newBuilder().apply {
        addQueryParameter("filter", "manga")
        addQueryParameter("rating", contentRating.apiValue)
        addQueryParameter("sort", sort)
        addQueryParameter("page", page.toString())
        addQueryParameter("perPage", perPage.toString())
        addQueryParameter("paginated", "1")
        if (query.isNotBlank()) addQueryParameter("q", query.trim())
        if (genres.isNotEmpty()) addQueryParameter("genres", genres.joinToString(","))
    }.build()

    private fun parseMangaList(response: Response): MangasPage {
        val result = response.parseAs<StoryListResponse>()
        return MangasPage(
            mangas = result.data.map { it.toSManga(apiUrl) },
            hasNextPage = result.meta.page < result.meta.totalPages,
        )
    }

    // ============================== Details ==============================

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        if (url.pathSegments.firstOrNull() != MANGA_PATH) return null

        val slug = url.pathSegments.getOrNull(1)?.takeIf { it.isNotEmpty() } ?: return null
        val story = fetchStory(slug)
        if (!story.isImageStory()) return null
        if (story.isAdult != (contentRating == ContentRating.NSFW)) return null

        return story.toSManga(apiUrl).apply { initialized = true }
    }

    override suspend fun fetchMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val story = fetchStory(mangaSlug(manga))
        return SMangaUpdate(
            manga = story.toSManga(apiUrl),
            chapters = story.toSChapters(),
        )
    }

    private suspend fun fetchStory(slug: String): StoryDto = client.get(storyApiUrl(slug), apiHeaders, Fetch.XHR).parseAs<StoryDto>()

    private fun storyApiUrl(slug: String): HttpUrl = "$apiUrl/api/stories".toHttpUrl().newBuilder()
        .addPathSegment(slug)
        .build()

    private fun mangaSlug(manga: SManga): String {
        val url = "$baseUrl${manga.url}".toHttpUrlOrNull() ?: throw Exception("Invalid manga URL")
        return url.pathSegments.getOrNull(1)?.takeIf { it.isNotEmpty() } ?: throw Exception("Invalid manga URL")
    }

    // =============================== Pages ===============================

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val url = "$baseUrl${chapter.url}".toHttpUrlOrNull() ?: throw Exception("Invalid chapter URL")
        val storySlug = url.pathSegments.getOrNull(1)?.takeIf { it.isNotEmpty() } ?: throw Exception("Invalid chapter URL")
        val chapterSlug = url.pathSegments.getOrNull(3)?.takeIf { it.isNotEmpty() } ?: throw Exception("Invalid chapter URL")

        val story = client.get(chapterApiUrl(storySlug, chapterSlug), apiHeaders, Fetch.XHR.from(getChapterUrl(chapter)))
            .parseAs<StoryDto>()
        return story.toPages(chapterSlug, apiUrl)
    }

    private fun chapterApiUrl(storySlug: String, chapterSlug: String): HttpUrl = "$apiUrl/api/stories".toHttpUrl().newBuilder()
        .addPathSegment(storySlug)
        .addPathSegment("chapters")
        .addPathSegment(chapterSlug)
        .build()

    // ============================== Filters ==============================

    override val supportsFilterFetching get() = true

    override suspend fun fetchFilterData(): JsonElement {
        val genres = loadGenres()
        val used = usedGenreSlugs(genres)
        return genres.filter { it.slug in used }.toJsonElement()
    }

    private suspend fun loadGenres(): List<Genre> {
        val genres = mutableListOf<Genre>()
        var page = 1

        while (true) {
            val result = client.get(genreListUrl(page), Fetch.XHR).parseAs<GenreListResponse>()
            genres += result.data
            if (page >= result.meta.totalPages) break
            page++
        }

        return genres
    }

    private fun genreListUrl(page: Int): HttpUrl = "$apiUrl/api/genres".toHttpUrl().newBuilder()
        .addQueryParameter("perPage", maxPageSize.toString())
        .addQueryParameter("page", page.toString())
        .build()

    /**
     * Genre slugs this source's catalog uses. The site's genre list covers every content type, so
     * without this it offers genres with nothing behind them.
     */
    private suspend fun usedGenreSlugs(genres: List<Genre>): Set<String> {
        val first = catalogPage(1)
        if (first.meta.totalPages > catalogScanPages) return probeGenreSlugs(genres)

        val slugs = mutableSetOf<String>()
        first.data.forEach { story -> slugs += story.genreSlugs() }
        for (page in 2..first.meta.totalPages) {
            catalogPage(page).data.forEach { story -> slugs += story.genreSlugs() }
        }
        return slugs
    }

    private suspend fun catalogPage(page: Int): StoryListResponse = client.get(storyListUrl(page, "", LATEST_SORT, perPage = maxPageSize), Fetch.XHR).parseAs()

    /** Paging through a large catalog costs far more requests than asking about each genre once. */
    private suspend fun probeGenreSlugs(genres: List<Genre>): Set<String> = coroutineScope {
        genres.map { genre -> async { if (genreHasStories(genre.slug)) genre.slug else null } }
            .awaitAll()
            .filterNotNull()
            .toSet()
    }

    private suspend fun genreHasStories(slug: String): Boolean = client.get(storyListUrl(1, "", LATEST_SORT, listOf(slug), perPage = 1), Fetch.XHR)
        .parseAs<StoryListResponse>()
        .data.isNotEmpty()

    override fun getFilterList(data: JsonElement?): FilterList {
        val genres = data?.parseAs<List<Genre>>()

        return FilterList(
            buildList {
                add(SortFilter())
                if (!genres.isNullOrEmpty()) add(GenreFilter(genres))
            },
        )
    }

    // ============================== Related ==============================

    override val supportsRelatedMangas get() = true

    override suspend fun fetchRelatedMangaList(manga: SManga): List<SManga> {
        val genre = manga.memo[GENRE_MEMO]?.stringOrNull ?: return emptyList()

        val response = client.get(storyListUrl(1, "", POPULAR_SORT, listOf(genre)), Fetch.XHR)
        return parseMangaList(response).mangas.filterNot { it.url == manga.url }
    }

    // The API caps perPage at 100, for stories and genres alike
    private val maxPageSize = 100

    // A catalog this small is scanned whole; a larger one is probed one genre at a time
    private val catalogScanPages = 5
}

/** Catalog a source lists; [apiValue] is the API's `rating` parameter. */
enum class ContentRating(val apiValue: String) {
    SAFE("safe"),
    NSFW("adult"),
}
