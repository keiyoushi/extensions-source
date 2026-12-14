package eu.kanade.tachiyomi.extension.zh.zaimanhua

import android.content.SharedPreferences
import android.util.Base64
import androidx.preference.EditTextPreference
import androidx.preference.ListPreference
import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.DEFAULT_CACHE_CONTROL
import keiyoushi.network.Fetch
import keiyoushi.network.fetch
import keiyoushi.network.get
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.getPreferences
import keiyoushi.utils.md5
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonString
import kotlinx.serialization.json.JsonElement
import okhttp3.CacheControl
import okhttp3.FormBody
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.Response
import java.io.IOException
import kotlin.time.Duration.Companion.seconds

@Source
abstract class Zaimanhua :
    KeiSource(),
    ConfigurableSource {

    private val useMobileWebApi get() = preferences.getBoolean(MOBILE_WEB_API_PREF, false)
    private val mobileBaseUrl = "https://m.zaimanhua.com"
    private val apiUrl get() = if (useMobileWebApi) "$mobileBaseUrl/api/app/v1" else "https://v4api.zaimanhua.com/app/v1"
    private val accountApiUrl get() = if (useMobileWebApi) "$mobileBaseUrl/lpi/v1" else "https://account-api.zaimanhua.com/v1"
    private val apiVersion get() = if (useMobileWebApi) MOBILE_API_VERSION else APP_API_VERSION
    private val pcApiUrl get() = "$baseUrl/api/v1/comic2"
    private val pcDetailUrl get() = "$pcApiUrl/comic/detail"

    private val preferences: SharedPreferences = getPreferences()

    override fun OkHttpClient.Builder.configureClient() = addInterceptor(::authIntercept)
        .addInterceptor(::imageRetryInterceptor)
        .addInterceptor(CommentsInterceptor)
        .rateLimit(5)

    private fun authIntercept(chain: Interceptor.Chain): Response {
        var request = chain.request()
        val username = preferences.getString(USERNAME_PREF, "")!!
        val password = preferences.getString(PASSWORD_PREF, "")!!
        var token = preferences.getString(TOKEN_PREF, "")!!
        var hasTriedLogin = false
        val url = request.url.toString()

        if ((url.startsWith(apiUrl) || url.startsWith(pcApiUrl)) && request.header("authorization") == null && username.isNotBlank() && password.isNotBlank()) {
            token = getToken(username, password)
            hasTriedLogin = true
            preferences.edit().apply {
                if (token.isBlank()) {
                    putString(TOKEN_PREF, "")
                    putString(USERNAME_PREF, "")
                    putString(PASSWORD_PREF, "").apply()
                } else {
                    putString(TOKEN_PREF, token).apply()
                    request = request.newBuilder().header("authorization", "Bearer $token").build()
                }
            }
        }
        val response = chain.proceed(request)
        if (!response.isSuccessful) return response
        // Only intercept detail/chapter api requests that need token
        val isCheckCanRead = url.startsWith("$apiUrl/comic/chapter") || url.startsWith("$apiUrl/comic/detail")
        if (!isCheckCanRead && !url.startsWith(pcApiUrl)) return response

        if (isCheckCanRead) {
            // If chapter/detail can read, return directly
            val responseBody = response.peekBody(Long.MAX_VALUE).stringCompat(response.header("Content-Encoding"))
            val canRead = responseBody.parseAs<ResponseDto<DataWrapperDto<CanReadDto>>>().data.data?.canRead ?: true
            if (canRead) return response
        }

        if (!isValid(token)) {
            if (hasTriedLogin) return response
            token = getToken(username, password)
            preferences.edit().apply {
                if (token.isBlank()) {
                    putString(TOKEN_PREF, "")
                    putString(USERNAME_PREF, "")
                    putString(PASSWORD_PREF, "")
                } else {
                    putString(TOKEN_PREF, token)
                }
            }.apply()
            if (token.isBlank()) return response
        } else if (request.header("authorization") == "Bearer $token") {
            return response
        }

        response.close()
        val authRequest = request.newBuilder().apply {
            header("authorization", "Bearer $token")
            cacheControl(CacheControl.FORCE_NETWORK)
        }.build()
        return chain.proceed(authRequest)
    }

    private fun Headers.Builder.setToken(token: String): Headers.Builder = apply {
        if (token.isNotBlank()) set("authorization", "Bearer $token")
    }

    private fun HttpUrl.Builder.addMobileApiVersion(): HttpUrl.Builder = apply {
        if (useMobileWebApi) addQueryParameter("_v", MOBILE_API_VERSION)
    }

    private val apiHeaders get() = headers.newBuilder().setToken(preferences.getString(TOKEN_PREF, "")!!).build()

    private fun isValid(token: String): Boolean {
        if (token.isBlank()) return false
        val parts = token.split(".")
        if (parts.size != 3) throw Exception("token格式错误，不符合JWT规范")
        val payload = Base64.decode(parts[1], Base64.URL_SAFE or Base64.NO_WRAP).toString(Charsets.UTF_8).parseAs<JwtPayload>()
        if (payload.expirationTime * 1000 < System.currentTimeMillis()) return false

        val userInfoUrl = "$accountApiUrl/userInfo/get".toHttpUrl().newBuilder()
            .addMobileApiVersion()
            .build()
        val response = client.newCall(
            Request.Builder()
                .url(userInfoUrl)
                .headers(headersBuilder().setToken(token).build())
                .cacheControl(USE_CACHE)
                .fetch(Fetch.XHR)
                .build(),
        ).execute().parseAs<SimpleResponseDto>()
        return response.errno == 0
    }

    private fun getToken(username: String, password: String): String {
        if (username.isBlank() || password.isBlank()) return ""
        val passwordEncoded =
            password.md5().toHexString()
        val formBody: RequestBody = FormBody.Builder()
            .addEncoded("username", username)
            .addEncoded("passwd", passwordEncoded)
            .apply { if (useMobileWebApi) add("_v", MOBILE_API_VERSION) }
            .build()
        val response = client.newCall(
            Request.Builder()
                .url("$accountApiUrl/login/passwd")
                .headers(headers)
                .post(formBody)
                .fetch(Fetch.XHR)
                .build(),
        ).execute().parseAs<ResponseDto<UserDto>>()
        return response.data.user?.token ?: ""
    }

    private val pcHeaders get() = apiHeaders.newBuilder().set("Platform", "pc").build()

    private fun <T> ResponseDto<DataWrapperDto<T>>.unwrap(): T {
        if (errmsg.isNotBlank()) throw Exception(errmsg)
        return data.data!!
    }

    // Detail
    override fun getMangaUrl(manga: SManga): String = "$mobileBaseUrl/pages/comic/detail?id=${manga.url}"

    // path: "/comic/detail/mangaId"
    private fun getMangaUrl(id: String): HttpUrl = "$apiUrl/comic/detail/$id?_v=$apiVersion".toHttpUrl()

    private suspend fun fetchMangaDetails(id: String): SManga = client.get(getMangaUrl(id), apiHeaders, Fetch.XHR)
        .parseAs<ResponseDto<DataWrapperDto<MangaDto>>>().unwrap().toSManga()

    // Chapter
    private suspend fun fetchChapterList(mangaId: String): List<SChapter> {
        var data = client.get(getMangaUrl(mangaId), pcHeaders, Fetch.XHR)
            .parseAs<ResponseDto<DataWrapperDto<ChapterDataDto>>>().unwrap()
        if (data.isHideChapter == 1 && data.canRead == true) {
            data = client.get("$pcDetailUrl?id=$mangaId", pcHeaders, Fetch.XHR)
                .parseAs<ResponseDto<DataWrapperDto<ChapterDataDto>>>().unwrap()
        }
        if (data.chapterList.isNullOrEmpty()) {
            throw Exception("章节列表为空，用户权限不足或漫画不存在")
        }
        return data.parseChapterList()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate = SMangaUpdate(
        manga = { if (fetchDetails) fetchMangaDetails(manga.url) else manga },
        chapters = { if (fetchChapters) fetchChapterList(manga.url) else chapters },
    )

    // PageList
    override fun getChapterUrl(chapter: SChapter): String {
        val (mangaId, chapterId) = chapter.url.split("/", limit = 2)
        return "$mobileBaseUrl/pages/comic/page?comic_id=$mangaId&chapter_id=$chapterId"
    }

    // path: "/comic/chapter/mangaId/chapterId"
    private fun pageListApiUrl(path: String) = "$apiUrl/comic/chapter/$path?_v=$apiVersion"

    private val h5Headers get() = apiHeaders.newBuilder().set("Platform", "h5").build()

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val data = client.get(pageListApiUrl(chapter.url), h5Headers, Fetch.XHR, USE_CACHE)
            .parseAs<ResponseDto<DataWrapperDto<ChapterImagesDto>>>().unwrap()
        if (!data.canRead) {
            throw Exception("用户权限不足，请提升用户等级")
        }
        val images = data.images
        val pageList = images.mapIndexedTo(ArrayList(images.size + 1)) { index, it ->
            val fragment = ImageRetryParamsDto(chapter.url, index).toJsonString()
            Page(index, imageUrl = "$it#$fragment")
        }
        if (preferences.getBoolean(COMMENTS_PREF, false)) {
            val (mangaId, chapterId) = chapter.url.split("/", limit = 2)
            pageList.add(Page(pageList.size, COMMENTS_FLAG, chapterCommentsUrl(mangaId, chapterId)))
        }
        return pageList
    }

    private fun imageRetryInterceptor(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val response = chain.proceed(request)
        val fragment = request.url.fragment
        if (response.isSuccessful || request.tag(String::class) != IMAGE_RETRY_FLAG || fragment == null) return response
        response.close()

        val params = fragment.parseAs<ImageRetryParamsDto>()
        val pageListResponse = client.newCall(
            Request.Builder()
                .url(pageListApiUrl(params.url))
                .headers(h5Headers)
                .cacheControl(USE_CACHE)
                .fetch(Fetch.XHR)
                .build(),
        ).execute()
        val result = pageListResponse.parseAs<ResponseDto<DataWrapperDto<ChapterImagesDto>>>()
        if (result.errmsg.isNotBlank()) {
            throw IOException(result.errmsg)
        } else {
            val imageUrl = result.data.data!!.images[params.index]
            return chain.proceed(
                Request.Builder()
                    .url(imageUrl)
                    .headers(headers)
                    .cacheControl(DEFAULT_CACHE_CONTROL)
                    .build(),
            )
        }
    }

    override fun getImageRequest(page: Page): Request {
        val isComments = page.url == COMMENTS_FLAG
        return super.getImageRequest(page).newBuilder().apply {
            if (isComments) headers(apiHeaders)
            tag(String::class, if (isComments) COMMENTS_FLAG else IMAGE_RETRY_FLAG)
        }.build()
    }

    // Popular
    private fun rankApiUrl(): HttpUrl.Builder = "$apiUrl/comic/rank/list".toHttpUrl().newBuilder()
        .addQueryParameter("tag_id", "0")
        .addMobileApiVersion()

    override suspend fun getPopularMangaList(page: Int): MangasPage = parseMangaList(
        client.get(
            rankApiUrl().apply {
                if (useMobileWebApi) {
                    addQueryParameter("by_time", "0")
                    addQueryParameter("rank_type", "0")
                }
                addQueryParameter("page", page.toString())
            }.build(),
            apiHeaders,
            Fetch.XHR,
        ),
    )

    private fun genreApiUrl(): HttpUrl.Builder = "$apiUrl/comic/filter/list".toHttpUrl().newBuilder()
        .addQueryParameter("size", DEFAULT_PAGE_SIZE.toString())
        .addMobileApiVersion()

    // Search
    private fun searchApiUrl(): HttpUrl.Builder = "$apiUrl/search/index".toHttpUrl().newBuilder()
        .addQueryParameter("source", "0")
        .addQueryParameter("size", DEFAULT_PAGE_SIZE.toString())
        .addMobileApiVersion()

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val ranking = filters.firstInstanceOrNull<RankingGroup>()
        val genres = filters.firstInstanceOrNull<GenreGroup>()
        val searchById = filters.firstInstanceOrNull<SearchByIdFilter>()?.state ?: false
        return when {
            query.isEmpty() && ranking != null && (ranking.state[0] as TimeFilter).state != 0 -> parseMangaList(
                client.get(
                    rankApiUrl().apply {
                        ranking.state.filterIsInstance<QueryFilter>().forEach { it.addQuery(this) }
                        addQueryParameter("page", page.toString())
                    }.build(),
                    apiHeaders,
                    Fetch.XHR,
                ),
            )

            query.isEmpty() && genres != null -> client.get(
                genreApiUrl().apply {
                    genres.state.filterIsInstance<QueryFilter>().forEach { it.addQuery(this) }
                    addQueryParameter("page", page.toString())
                }.build(),
                apiHeaders,
                Fetch.XHR,
            ).parseAs<ResponseDto<PageDto>>().data.toMangasPage(page)

            query.isNotBlank() && searchById && query.toIntOrNull()?.let { it > 0 } ?: false ->
                MangasPage(listOf(fetchMangaDetails(query)), false)

            else -> client.get(
                searchApiUrl().apply {
                    addQueryParameter("keyword", query)
                    addQueryParameter("page", page.toString())
                }.build(),
                apiHeaders,
                Fetch.XHR,
            ).parseAs<ResponseDto<PageDto>>().data.toMangasPage(page)
        }
    }

    // Latest
    // "$apiUrl/comic/update/list/1/$page" is same content
    override suspend fun getLatestMangaList(page: Int): MangasPage = parseMangaList(
        client.get(
            "$apiUrl/comic/update/list/0/$page".toHttpUrl().newBuilder()
                .addMobileApiVersion()
                .build(),
            apiHeaders,
            Fetch.XHR,
        ),
    )

    private fun parseMangaList(response: Response): MangasPage {
        val mangas = response.parseAs<ResponseDto<List<PageItemDto>?>>().data
        if (mangas.isNullOrEmpty()) {
            throw Exception("没有更多结果了")
        }
        return MangasPage(mangas.map { it.toSManga() }, true)
    }

    override fun getFilterList(data: JsonElement?) = FilterList(
        SearchByIdFilter(),
        RankingGroup(),
        Filter.Separator(),
        Filter.Header("分类(搜索/查看排行榜时无效)"),
        GenreGroup(),
    )

    private fun chapterCommentsUrl(comicId: String, chapterId: String) = "$apiUrl/viewpoint/list".toHttpUrl().newBuilder()
        .addQueryParameter("comicId", comicId)
        .addQueryParameter("chapterId", chapterId)
        .addMobileApiVersion()
        .build()
        .toString()

    companion object {
        val USE_CACHE = CacheControl.Builder().maxStale(170.seconds).build()
        const val MOBILE_WEB_API_PREF = "MOBILE_WEB_API"
        const val APP_API_VERSION = "2.2.5"
        const val MOBILE_API_VERSION = "15"
        const val USERNAME_PREF = "USERNAME"
        const val PASSWORD_PREF = "PASSWORD"
        const val TOKEN_PREF = "TOKEN"
        const val COMMENTS_PREF = "COMMENTS"
        const val COMMENTS_FLAG = "COMMENTS"
        const val IMAGE_RETRY_FLAG = "IMAGE_RETRY"
        const val DEFAULT_PAGE_SIZE = 20
    }

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        ListPreference(screen.context).apply {
            SwitchPreferenceCompat(screen.context).apply {
                key = MOBILE_WEB_API_PREF
                title = "使用手机端网页接口"
                setDefaultValue(false)
            }.let(screen::addPreference)

            SwitchPreferenceCompat(screen.context).apply {
                key = COMMENTS_PREF
                title = "章末吐槽页"
                summary = "修改后，已加载的章节需要清除章节缓存才能生效。"
                setDefaultValue(false)
            }.let(screen::addPreference)

            EditTextPreference(screen.context).apply {
                key = USERNAME_PREF
                title = "用户名"
                summary = "该配置被修改后，会清空令牌(Token)以便重新登录；如果登录失败，会清空该配置"
                setOnPreferenceChangeListener { _, _ ->
                    // clean token after username/password changed
                    preferences.edit().putString(TOKEN_PREF, "").apply()
                    true
                }
            }.let(screen::addPreference)

            EditTextPreference(screen.context).apply {
                key = PASSWORD_PREF
                title = "密码"
                summary = "该配置被修改后，会清空令牌(Token)以便重新登录；如果登录失败，会清空该配置"
                setOnPreferenceChangeListener { _, _ ->
                    // clean token after username/password changed
                    preferences.edit().putString(TOKEN_PREF, "").apply()
                    true
                }
            }.let(screen::addPreference)

            EditTextPreference(screen.context).apply {
                key = TOKEN_PREF
                title = "令牌(Token)"
                summary = "当前登录状态：${
                    if (preferences.getString(TOKEN_PREF, "").isNullOrEmpty()) "未登录" else "已登录"
                }\n填写用户名和密码后，不会立刻尝试登录，会在下次请求时自动尝试"

                setEnabled(false)
            }.let(screen::addPreference)
        }
    }
}
