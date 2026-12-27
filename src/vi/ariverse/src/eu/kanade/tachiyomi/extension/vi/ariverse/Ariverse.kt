package eu.kanade.tachiyomi.extension.vi.ariverse

import android.content.SharedPreferences
import androidx.preference.CheckBoxPreference
import androidx.preference.PreferenceScreen
import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.post
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.getLocalStorage
import keiyoushi.utils.getPreferences
import keiyoushi.utils.parseAs
import keiyoushi.utils.stringOrNull
import keiyoushi.utils.toJsonElement
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonElement
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient

@Source
abstract class Ariverse :
    KeiSource(),
    ConfigurableSource {

    private val apiUrl get() = baseUrl.replace("https://", "https://be.") + "/api/v1"

    private val imageUrl get() = baseUrl.replace("https://", "https://img.")

    private val preferences: SharedPreferences = getPreferences()

    private val allowR18 get() = preferences.getBoolean("pref_r18", false)

    // ============================== Client ================================

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = apply {
        addInterceptor(authInterceptor())
        rateLimit(3)
    }

    // ============================== Auth ====================================

    @Volatile
    private var cachedAuthToken: String? = null

    @Volatile
    private var notLoggedIn = false

    @Volatile
    private var r18ConfirmSent = false

    private val authMutex = Mutex()

    // WebView respawned per read — skip while logged out, re-arm on auth failure.
    private suspend fun loadAuthToken() {
        if (cachedAuthToken != null || notLoggedIn) {
            confirmR18()
            return
        }
        authMutex.withLock {
            if (cachedAuthToken == null && !notLoggedIn) {
                val token = readWebViewToken()
                if (token.isNullOrBlank()) {
                    notLoggedIn = true
                } else {
                    cachedAuthToken = token
                }
            }
        }
        confirmR18()
    }

    private suspend fun readWebViewToken(): String? = try {
        getLocalStorage(baseUrl, "token")
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private suspend fun retryLoginCheck() {
        authMutex.withLock { notLoggedIn = false }
        loadAuthToken()
    }

    private suspend fun confirmR18() {
        if (!allowR18 || r18ConfirmSent || cachedAuthToken == null) return
        authMutex.withLock {
            if (r18ConfirmSent) return
            runCatching {
                client.post("$apiUrl/auth/confirm-18", Fetch.XHR, FormBody.Builder().build())
            }.onSuccess { r18ConfirmSent = true }
        }
    }

    private fun authInterceptor() = Interceptor { chain ->
        val original = chain.request()
        val isApi = original.url.host == apiUrl.toHttpUrl().host
        if (!isApi) return@Interceptor chain.proceed(original)

        val request = original.newBuilder().apply {
            header("Accept", "application/json")
            cachedAuthToken?.let { header("Authorization", "Bearer $it") }
        }.build()
        chain.proceed(request)
    }

    // ============================== Popular ===============================

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        loadAuthToken()
        val url = "$apiUrl/stories/hot".toHttpUrl().newBuilder()
            .addQueryParameter("type", "comic")
            .addQueryParameter("is_18_plus", if (allowR18) "1" else "0")
            .addQueryParameter("limit", "50")
            .addQueryParameter("period", "week")
            .build()
        val result = client.get(url, Fetch.XHR).parseAs<HotStoryListResponse>()

        val mangas = result.data.map { it.toSManga(imageUrl) }

        return MangasPage(mangas, false)
    }

    // ============================== Latest ================================

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        loadAuthToken()
        val url = "$apiUrl/stories".toHttpUrl().newBuilder()
            .addQueryParameter("type", "comic")
            .addQueryParameter("is_18_plus", if (allowR18) "1" else "0")
            .addQueryParameter("sort", "updated_at")
            .addQueryParameter("order", "desc")
            .addQueryParameter("per_page", "50")
            .addQueryParameter("page", page.toString())
            .build()
        val result = client.get(url, Fetch.XHR).parseAs<StoryListResponse>()
        return parseMangaPage(result)
    }

    // ============================== Search ================================

    override suspend fun getSearchMangaList(
        page: Int,
        query: String,
        filters: FilterList,
    ): MangasPage {
        loadAuthToken()
        val url = "$apiUrl/stories".toHttpUrl().newBuilder().apply {
            addQueryParameter("type", "comic")
            addQueryParameter("is_18_plus", if (allowR18) "1" else "0")
            addQueryParameter("per_page", "50")
            addQueryParameter("page", page.toString())

            if (query.isNotBlank()) {
                addQueryParameter("q", query)
            }

            filters.forEach { filter ->
                when (filter) {
                    is GenreFilter -> {
                        val selected = filter.selectedValues()
                        if (selected.isNotEmpty()) {
                            addQueryParameter("genre", selected.joinToString(","))
                        }
                    }
                    is StatusFilter -> {
                        filter.toUriPart()?.let { addQueryParameter("status", it) }
                    }
                    is SortFilter -> {
                        filter.toSortValue()?.let { addQueryParameter("sort", it) }
                        filter.toOrderValue()?.let { addQueryParameter("order", it) }
                    }
                    else -> {}
                }
            }
        }.build()

        val result = client.get(url, Fetch.XHR).parseAs<StoryListResponse>()
        return parseMangaPage(result)
    }

    private fun parseMangaPage(result: StoryListResponse): MangasPage {
        val mangas = result.data.map { it.toSManga(imageUrl) }

        val hasNextPage = result.currentPage < result.lastPage

        return MangasPage(mangas, hasNextPage)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        if (url.pathSegments.getOrNull(0) != "comic" || url.pathSegments.getOrNull(1) != "story") return null
        val slug = url.pathSegments.getOrNull(2) ?: return null
        if (slug.isBlank()) return null

        loadAuthToken()
        return getStoryDetail(slug).toSManga(imageUrl, fullDetails = true)
    }

    // ============================== Filters ===============================

    override val supportsFilterFetching get() = true

    override suspend fun fetchFilterData(): JsonElement {
        loadAuthToken()
        return client.get("$apiUrl/genres", Fetch.XHR)
            .parseAs<GenreListResponse>().data.toJsonElement()
    }

    override fun getFilterList(data: JsonElement?): FilterList = getFilters(data?.parseAs<List<Genre>>())

    // ============================== Details + Chapters ====================

    private suspend fun getStoryDetail(slug: String): Story {
        var response = client.get("$apiUrl/stories/$slug", Fetch.XHR, ensureSuccess = false)
        // May have failed because the user just logged in and the token was not loaded yet.
        if (!response.isSuccessful && cachedAuthToken == null) {
            response.close()
            retryLoginCheck()
            response = client.get("$apiUrl/stories/$slug", Fetch.XHR, ensureSuccess = false)
        }
        if (response.isSuccessful) return response.parseAs<StoryDetailResponse>().data

        val code = response.code
        val apiMessage = response.use {
            if (it.body.contentType()?.subtype?.contains("json") == true) {
                it.parseAs<ApiError>().message
            } else {
                null
            }
        }
        if (!apiMessage.isNullOrBlank()) throw Exception(apiMessage)
        throw HttpException(code)
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        loadAuthToken()
        val slug = manga.url.substringAfterLast("/")
        val memoTeam = manga.memo["team"]?.stringOrNull
            ?.split(",")
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
        val detail = if (fetchDetails || (fetchChapters && memoTeam == null)) {
            getStoryDetail(slug)
        } else {
            null
        }

        return SMangaUpdate(
            manga = {
                if (fetchDetails) {
                    detail!!.toSManga(imageUrl, fullDetails = true)
                } else {
                    manga
                }
            },
            chapters = {
                if (fetchChapters) {
                    val scanlators = memoTeam ?: detail?.teamNames().orEmpty()
                    client.get("$apiUrl/stories/$slug/chapters", Fetch.XHR)
                        .parseAs<ChapterListResponse>().data.toSChapters(scanlators)
                        .sortedByDescending { it.number!! }
                } else {
                    chapters
                }
            },
        )
    }

    // ============================== Pages =================================

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        loadAuthToken()
        val segments = (baseUrl + chapter.url).toHttpUrl().pathSegments
        val storySlug = segments[2]
        val chapterSlug = segments[3]
        val url = "$apiUrl/stories/$storySlug/chapters/$chapterSlug".toHttpUrl()
        var chapterDetail = client.get(url, Fetch.XHR).parseAs<ChapterDetailResponse>().data

        if (chapterDetail.contentLocked && cachedAuthToken == null) {
            retryLoginCheck()
            if (cachedAuthToken != null) {
                chapterDetail = client.get(url, Fetch.XHR).parseAs<ChapterDetailResponse>().data
            }
        }

        if (chapterDetail.contentLocked) {
            val hint = chapterDetail.contentGatingMessage
                ?.takeUnless { it.isBlank() }
                ?.let { "\n($it)" }
                .orEmpty()
            throw Exception(loginWebviewMessage + hint)
        }

        val content = chapterDetail.content.orEmpty()
        if (content.isEmpty()) return emptyList()

        return content.mapIndexed { index, imageUrl ->
            Page(index, imageUrl = imageUrl)
        }
    }

    // ============================== Related ===============================

    override val supportsRelatedMangas get() = true

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> {
        loadAuthToken()
        val slug = manga.url.substringAfterLast("/")
        val genreSlug = manga.memo["genreSlug"]?.stringOrNull ?: return emptyList()

        val result = client.get(
            "$apiUrl/stories".toHttpUrl().newBuilder()
                .addQueryParameter("type", "comic")
                .addQueryParameter("genre", genreSlug)
                .addQueryParameter("per_page", "12")
                .addQueryParameter("page", "1")
                .build(),
            Fetch.XHR,
        ).parseAs<StoryListResponse>()

        return result.data
            .filter { it.slug != slug }
            .map { it.toSManga(imageUrl) }
    }

    // ============================== Settings ==============================

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        CheckBoxPreference(screen.context).apply {
            key = "pref_r18"
            title = "Hiển thị nội dung 18+"
            summary = "Cần đăng nhập bằng WebView. Bật tùy chọn này đồng nghĩa bạn xác nhận đã đủ 18 tuổi - tiện ích sẽ tự xác nhận trên tài khoản."
            setDefaultValue(false)
        }.let(screen::addPreference)
    }

    private val loginWebviewMessage = "Vui lòng đăng nhập vào tài khoản phù hợp qua WebView để đọc chương này"
}
