package eu.kanade.tachiyomi.multisrc.iken

import android.content.SharedPreferences
import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.lib.i18n.Intl
import keiyoushi.network.Fetch
import keiyoushi.network.fetch
import keiyoushi.network.get
import keiyoushi.network.post
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.asJsoup
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.int
import keiyoushi.utils.parseAs
import keiyoushi.utils.string
import keiyoushi.utils.toJsonRequestBody
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonElement
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.internal.closeQuietly
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours

abstract class Iken :
    KeiSource(),
    ConfigurableSource {

    protected open val apiUrl: String
        get() = baseUrl.replace("https://", "https://api.")

    // The site's shield rejects requests that have no cookie of it with a 403, while a browser's
    // first visit gets a challenge that sets one. Load the home page to get the cookie, then retry.
    private fun HttpUrl.hasShieldCookie() = client.cookieJar.loadForRequest(this)
        .any { it.name.contains(SHIELD_COOKIE) }

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = addInterceptor { chain ->
        val request = chain.request()
        val response = chain.proceed(request)

        if (response.code == 403 && !request.url.hasShieldCookie()) {
            response.close()
            val homeRequest = Request.Builder()
                .url(baseUrl)
                .headers(headers)
                .fetch(Fetch.DOCUMENT)
                .build()
            chain.proceed(homeRequest).close()
            return@addInterceptor chain.proceed(request)
        }
        response
    }

    private val preferences: SharedPreferences by getPreferencesLazy()

    protected val intl = Intl(
        language = lang,
        baseLanguage = "en",
        availableLanguages = setOf("en", "ar"),
        classLoader = this::class.java.classLoader!!,
    )

    /**
     * Whether the extension should report view updates to the source website
     * through `analytics/updateViews`.
     *
     * Set to false to disable sending the request.
     */
    protected open val sendUpdateViews: Boolean = true

    /**
     * The number of items to fetch per page in search/popular/latest requests.
     */
    protected open val perPage: Int = 18

    /**
     * Whether image URLs should be sorted by their filenames
     */
    protected open val sortPagesByFilename = false

    /**
     * Hides novels that `api/query` lists under a comic series type,
     * using the novel ids from `api/posts`.
     */
    protected open val hideNovelsListedAsComics = false
    protected open val chapterPagesFromHtml = false

    // ============================== Popular ==============================

    // Popular (Search with popular order and nothing else)
    protected open val popularFilter by lazy {
        FilterList(SortFilter("", sortFilterKey, sortOptions, sortOptions[1].second))
    }

    override suspend fun getPopularMangaList(page: Int) = getSearchMangaList(page, "", popularFilter)

    // ============================== Latest ===============================

    // Latest (Search with update order and nothing else)
    protected open val latestFilter by lazy {
        FilterList(SortFilter("", sortFilterKey, sortOptions))
    }

    override suspend fun getLatestMangaList(page: Int) = getSearchMangaList(page, "", latestFilter)

    // ============================== Search ===============================

    // Server pages skipped per query for holding only novels
    private val skippedPages = ConcurrentHashMap<String, Int>()

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = "$apiUrl/api/query".toHttpUrl().newBuilder().apply {
            addQueryParameter("perPage", perPage.toString())
            addQueryParameter("searchTerm", query.trim())
            filters.filterIsInstance<UrlPartFilter>().forEach {
                it.addUrlParameter(this)
            }
        }.build()
        val key = url.toString()
        var skipped = if (page == 1) 0 else skippedPages[key] ?: 0

        while (true) {
            val pageUrl = url.newBuilder()
                .addQueryParameter("page", (page + skipped).toString())
                .build()
            val mangasPage = parseSearchMangaList(client.get(pageUrl, Fetch.XHR))
            if (mangasPage.mangas.isNotEmpty() || !mangasPage.hasNextPage) {
                if (mangasPage.hasNextPage && skipped > 0) skippedPages[key] = skipped else skippedPages.remove(key)
                return mangasPage
            }
            skipped++
        }
    }

    protected open suspend fun parseSearchMangaList(response: Response): MangasPage {
        val data = response.parseAs<SearchResponse>()
        val page = response.request.url.queryParameter("page")!!.toInt()
        val novelIds = if (hideNovelsListedAsComics) getNovelIds() else emptySet()

        val entries = data.posts
            .filterNot { it.isNovel || it.id in novelIds }
            .map { it.toSManga() }

        return MangasPage(entries, data.totalCount > (page * perPage))
    }

    private var cachedNovelIds: Set<Int>? = null
    private var novelIdsFetchTime = 0L
    private val novelIdsMutex = Mutex()

    private suspend fun getNovelIds(): Set<Int> = novelIdsMutex.withLock {
        cachedNovelIds?.takeIf { Clock.System.now().toEpochMilliseconds() - novelIdsFetchTime < 1.hours.inWholeMilliseconds }
            ?: buildSet {
                var page = 1
                do {
                    val url = "$apiUrl/api/posts".toHttpUrl().newBuilder()
                        .addQueryParameter("page", page++.toString())
                        .addQueryParameter("perPage", "100")
                        .build()
                    val data = client.get(url, Fetch.XHR).parseAs<PostsResponse>()
                    data.novelPosts.mapTo(this) { it.id }
                } while (data.novelPosts.isNotEmpty() && size < data.novelTotalCount)
            }.also {
                cachedNovelIds = it
                novelIdsFetchTime = Clock.System.now().toEpochMilliseconds()
            }
    }

    // ============================== Filters ==============================

    override val supportsFilterFetching get() = true

    protected open val statusFilterKey: String = "seriesStatus"

    protected open val statusFilterOptions: Options =
        listOf(
            intl["status_filter_all"] to "",
            intl["status_filter_ongoing"] to "ONGOING",
            intl["status_filter_completed"] to "COMPLETED",
            intl["status_filter_canceled"] to "CANCELLED",
            intl["status_filter_dropped"] to "DROPPED",
            intl["status_filter_coming_soon"] to "COMING_SOON",
            intl["status_filter_mass_released"] to "MASS_RELEASED",
        )

    protected open val typeFilterKey: String = "seriesType"

    protected open val typeFilterOptions: Options =
        listOf(
            intl["type_filter_all"] to "",
            intl["type_filter_manga"] to "MANGA",
            intl["type_filter_manhua"] to "MANHUA",
            intl["type_filter_manhwa"] to "MANHWA",
            intl["type_filter_russian"] to "RUSSIAN",
            intl["type_filter_spanish"] to "SPANISH",
        )

    protected open val sortOptions: Options =
        listOf(
            intl["sort_by_last_chapter"] to "lastChapterAddedAt",
            intl["sort_by_views"] to "totalViews",
            intl["sort_by_added_date"] to "createdAt",
            intl["sort_by_chapters_count"] to "chaptersCount",
            intl["sort_by_alphabetical"] to "postTitle",
        )

    protected open val sortFilterKey: String = "orderBy"

    protected open val sortDirectionOptions: Options =
        listOf(
            intl["sort_direction_descending"] to "desc",
            intl["sort_direction_ascending"] to "asc",
        )

    protected open val sortDirectionFilterKey: String = "orderDirection"

    protected open val genreFilterKey: String = "genreIds"

    override suspend fun fetchFilterData(): JsonElement = client.get("$apiUrl/api/genres", Fetch.XHR).parseAs<JsonElement>()

    override fun getFilterList(data: JsonElement?): FilterList {
        val genresList = data?.let {
            it.parseAs<List<Genre>>().map { it.name to it.id.toString() }
        }

        val filters = mutableListOf<Filter<*>>(
            StatusFilter(intl["status_filter_title"], statusFilterKey, statusFilterOptions),
            TypeFilter(intl["type_filter_title"], typeFilterKey, typeFilterOptions),
            SortFilter(intl["sort_by_title"], sortFilterKey, sortOptions),
            SortFilter(intl["sort_direction_title"], sortDirectionFilterKey, sortDirectionOptions),
        ).filterNot { filter ->
            filter is Filter.Select<*> && filter.values.isEmpty()
        }.toMutableList()

        if (!genresList.isNullOrEmpty()) {
            filters +=
                listOf(
                    Filter.Separator(),
                    Filter.Header(intl["genre_filter_header"]),
                    GenreFilter(
                        title = intl["genre_filter_title"],
                        genreFilterKey,
                        genres = genresList,
                    ),
                )
        }

        return FilterList(filters)
    }

    // ============================== Details ==============================

    private suspend fun getMangaDetails(slug: String): MangaDto {
        val mangaUrl = "$apiUrl/api/post".toHttpUrl().newBuilder()
            .addQueryParameter("postSlug", slug)
            .build()

        val response = client.get(mangaUrl, Fetch.DOCUMENT)
        val data = response.parseAs<MangaDto>()
        if (data.post.isNovel) throw IOException("Novels are unsupported")
        updateViews(data.post.id)
        return data
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.pathSegments.size >= 2) {
            val slug = url.pathSegments[1]
            val details = getMangaDetails(slug)
            return details.post.toSManga().apply {
                initialized = true
            }
        }

        throw Exception("Unsupported URL")
    }

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/series/${manga.url.substringBeforeLast("#")}"

    protected val showLockedChapters get() = preferences.getBoolean(SHOW_LOCKED_CHAPTER_PREF_KEY, false)

    protected fun List<Chapter>.getVisible(slug: String): List<SChapter> = (
        filter { showLockedChapters || !it.isLocked() }.map { it.toSChapter(slug) }
        )

    private var useChaptersApi: Boolean
        get() = preferences.getBoolean(USE_CHAPTERS_API_PREF_KEY, false)
        set(value) = preferences.edit().putBoolean(USE_CHAPTERS_API_PREF_KEY, value).apply()

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val slug = manga.url.substringBeforeLast("#")
        val id = manga.url.substringAfterLast("#")

        val details = if (fetchDetails || !useChaptersApi) getMangaDetails(slug) else null

        // Switch to chapters endpoint if mismatch detected
        val total = details?.totalChapterCount
        if (!useChaptersApi && details != null && total != null && total > details.post.chapters.size) useChaptersApi = true
        val chaptersApi = useChaptersApi

        return SMangaUpdate(
            manga = { details?.post?.toSManga() ?: manga },
            chapters = {
                if (!chaptersApi) {
                    details!!.post.chapters.getVisible(slug)
                } else if (fetchChapters) {
                    val response = client.get("$apiUrl/api/chapters?postId=$id", Fetch.XHR)
                    val chaptersResult = response.parseAs<ChapterDto>().post.chapters.getVisible(slug)
                    val mangaChapters = details?.post?.chapters?.getVisible(slug).orEmpty()
                    // Revert to manga object chapters just in case
                    if (chaptersResult.size <= mangaChapters.size) {
                        useChaptersApi = false
                        mangaChapters
                    } else {
                        chaptersResult
                    }
                } else {
                    chapters
                }
            },
        )
    }

    // ========================= Related Manga =========================

    override val supportsRelatedMangas get() = true

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> {
        val id = manga.url.substringAfterLast("#")
        val response = client.get("$apiUrl/api/recommendations?postId=$id&limit=25", Fetch.XHR)

        return response.parseAs<RelatedMangaDto>().recommendations.filterNot {
            it.isNovel
        }.map { it.toSManga() }
    }

    // ============================== Pages ==============================

    override fun getChapterUrl(chapter: SChapter): String {
        val seriesSlug = chapter.memo["seriesSlug"]!!.string
        val slug = chapter.memo["slug"]!!.string
        return "$baseUrl/series/$seriesSlug/$slug"
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val id = chapter.memo["id"]?.int ?: throw Exception("Refresh Chapter List")
        if (chapterPagesFromHtml) {
            val urls = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
                .select("img[data-reader-page-image], .comic-images-wrapper img")
                .map { it.absUrl("src") }
            updateViews(null, id)
            return urls.mapIndexed { idx, url -> Page(idx, imageUrl = url) }
        }
        val response = client.get("$apiUrl/api/chapter?chapterId=$id", Fetch.XHR)

        val data = response.parseAs<PageResponse>().chapter

        if (data.isShortLinkLocked) {
            throw Exception("Chapter locked (short link)")
        }

        if (data.isLockedByCoins) {
            throw Exception("Chapter locked (coins required)")
        }

        if (data.isPermanentlyLocked) {
            throw Exception("Chapter permanently locked")
        }

        updateViews(null, id)

        val sortedPages = if (sortPagesByFilename) {
            data.images.sortedWith(
                compareBy { page ->
                    val filename = page.url.substringAfterLast('/')
                    NUMBER_REGEX.find(filename)?.value?.toIntOrNull() ?: Int.MAX_VALUE
                },
            )
        } else {
            data.images.sortedBy { it.order ?: Int.MAX_VALUE }
        }

        return sortedPages.mapIndexed { idx, p ->
            Page(idx, imageUrl = p.url.replace(" ", "%20"))
        }
    }

    // ============================== View =============================

    /**
     * Sends a request to increment view counter
     */
    protected open fun updateViews(postId: Int? = null, chapterId: Int? = null) {
        if (!sendUpdateViews || (postId ?: chapterId) == null) return

        client.newCall(
            Request.Builder()
                .url("$apiUrl/api/analytics/updateViews")
                .headers(headers)
                .post(ViewQuery(postId, chapterId).toJsonRequestBody())
                .fetch(Fetch.XHR)
                .build(),
        ).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = Unit
            override fun onResponse(call: Call, response: Response) {
                response.closeQuietly()
            }
        })
    }

    // ============================== Preferences ==============================

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        SwitchPreferenceCompat(screen.context).apply {
            key = SHOW_LOCKED_CHAPTER_PREF_KEY
            title = intl["show_inaccessible_title"]
            setDefaultValue(false)
        }.also(screen::addPreference)
    }

    companion object {
        const val SHOW_LOCKED_CHAPTER_PREF_KEY = "pref_show_locked_chapters"
        const val USE_CHAPTERS_API_PREF_KEY = "pref_use_chapters_api"
        private const val SHIELD_COOKIE = "vShield"
        val NUMBER_REGEX = Regex("\\d+")
    }
}
