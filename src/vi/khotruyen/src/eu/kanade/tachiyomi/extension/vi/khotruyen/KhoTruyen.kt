package eu.kanade.tachiyomi.extension.vi.khotruyen

import android.content.SharedPreferences
import androidx.preference.ListPreference
import androidx.preference.PreferenceScreen
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.getPreferencesLazy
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
import okhttp3.OkHttpClient
import okhttp3.Response

@Source
abstract class KhoTruyen :
    KeiSource(),
    ConfigurableSource {

    private val preferences: SharedPreferences by getPreferencesLazy()

    private val contentMode: ContentMode
        get() = ContentMode.entries
            .firstOrNull { it.value == preferences.getString(CONTENT_MODE_PREF, null) }
            ?: ContentMode.BOTH

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        ListPreference(screen.context).apply {
            key = CONTENT_MODE_PREF
            title = "Nội dung hiển thị"
            entries = ContentMode.entries.map { it.label }.toTypedArray()
            entryValues = ContentMode.entries.map { it.value }.toTypedArray()
            setDefaultValue(ContentMode.BOTH.value)
            summary = "%s"
        }.also(screen::addPreference)
    }

    protected open val apiUrl: String
        get() = "https://api." + baseUrl.toHttpUrl().host

    private val apiHeaders: Headers
        get() = headersBuilder()
            .set("Accept", "application/json")
            .build()

    // Page images are CDN assets; only the JSON endpoints need spacing out
    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = rateLimit(5) { !it.encodedPath.startsWith("/api/assets/") }

    // ============================== Popular ==============================

    override suspend fun getPopularMangaList(page: Int): MangasPage = parseMangaList(client.get(storyListUrl(page, "", POPULAR_SORT), Fetch.XHR))

    // =============================== Latest ===============================

    override suspend fun getLatestMangaList(page: Int): MangasPage = parseMangaList(client.get(storyListUrl(page, "", LATEST_SORT), Fetch.XHR))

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
        rating: String? = contentMode.rating,
    ): HttpUrl = "$apiUrl/api/stories".toHttpUrl().newBuilder().apply {
        addQueryParameter("filter", "manga")
        rating?.let { addQueryParameter("rating", it) }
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
        if (!contentMode.allows(story.isAdult)) return null

        return story.toSManga(apiUrl).apply { initialized = true }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val story = fetchStory(mangaSlug(manga))
        return SMangaUpdate(
            manga = { if (fetchDetails) story.toSManga(apiUrl) else manga },
            chapters = { if (fetchChapters) story.toSChapters() else chapters },
        )
    }

    private suspend fun fetchStory(slug: String): StoryDto = client.get(storyApiUrl(slug), apiHeaders, Fetch.XHR).parseAs<StoryDto>()

    private fun storyApiUrl(slug: String): HttpUrl = "$apiUrl/api/stories".toHttpUrl().newBuilder()
        .addPathSegment(slug)
        .build()

    private fun mangaSlug(manga: SManga): String {
        val segments = (baseUrl + manga.url).toHttpUrl().pathSegments
        return segments[1]
    }

    // =============================== Pages ===============================

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val segments = (baseUrl + chapter.url).toHttpUrl().pathSegments
        val storySlug = segments[1]
        val chapterSlug = segments[3]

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
        return coroutineScope {
            val safe = async { usedGenreSlugs(genres, ContentMode.MANGA) }
            val adult = async { usedGenreSlugs(genres, ContentMode.HENTAI) }
            FilterData(genres, safe.await(), adult.await()).toJsonElement()
        }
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
    private suspend fun usedGenreSlugs(genres: List<Genre>, mode: ContentMode): List<String> {
        val first = catalogPage(1, mode)
        if (first.meta.totalPages > catalogScanPages) return probeGenreSlugs(genres, mode)

        val slugs = mutableSetOf<String>()
        first.data.forEach { story -> slugs += story.genreSlugs() }
        for (page in 2..first.meta.totalPages) {
            catalogPage(page, mode).data.forEach { story -> slugs += story.genreSlugs() }
        }
        return slugs.toList()
    }

    private suspend fun catalogPage(page: Int, mode: ContentMode): StoryListResponse = client.get(
        storyListUrl(page, "", LATEST_SORT, perPage = maxPageSize, rating = mode.rating),
        Fetch.XHR,
    ).parseAs()

    /** Paging through a large catalog costs far more requests than asking about each genre once. */
    private suspend fun probeGenreSlugs(genres: List<Genre>, mode: ContentMode): List<String> = coroutineScope {
        genres.map { genre -> async { if (genreHasStories(genre.slug, mode)) genre.slug else null } }
            .awaitAll()
            .filterNotNull()
    }

    private suspend fun genreHasStories(slug: String, mode: ContentMode): Boolean = client.get(
        storyListUrl(1, "", LATEST_SORT, listOf(slug), perPage = 1, rating = mode.rating),
        Fetch.XHR,
    ).parseAs<StoryListResponse>()
        .data.isNotEmpty()

    override fun getFilterList(data: JsonElement?): FilterList {
        val filterData = data?.parseAs<FilterData>()

        return FilterList(
            buildList {
                add(SortFilter())
                if (filterData != null) {
                    val used = when (contentMode) {
                        ContentMode.BOTH -> filterData.safe + filterData.adult
                        ContentMode.MANGA -> filterData.safe
                        ContentMode.HENTAI -> filterData.adult
                    }.toSet()
                    val genres = filterData.genres.filter { it.slug in used }
                    if (genres.isNotEmpty()) add(GenreFilter(genres))
                }
            },
        )
    }

    // ============================== Related ==============================

    override val supportsRelatedMangas get() = true

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> {
        val genre = manga.memo[GENRE_MEMO]?.stringOrNull ?: return emptyList()

        val response = client.get(storyListUrl(1, "", POPULAR_SORT, listOf(genre)), Fetch.XHR)
        return parseMangaList(response).mangas.filterNot { it.url == manga.url }
    }

    // The API caps perPage at 100, for stories and genres alike
    private val maxPageSize = 100

    // A catalog this small is scanned whole; a larger one is probed one genre at a time
    private val catalogScanPages = 5

    companion object {
        private const val CONTENT_MODE_PREF = "content_mode"
    }
}

/** Catalog the source lists; [rating] is the API's `rating` parameter, null lists everything. */
enum class ContentMode(val value: String, val label: String, val rating: String?) {
    BOTH("both", "Manga và Hentai", null),
    MANGA("manga", "Chỉ Manga", "safe"),
    HENTAI("hentai", "Chỉ Hentai", "adult"),
    ;

    fun allows(isAdult: Boolean): Boolean = when (this) {
        BOTH -> true
        MANGA -> !isAdult
        HENTAI -> isAdult
    }
}
