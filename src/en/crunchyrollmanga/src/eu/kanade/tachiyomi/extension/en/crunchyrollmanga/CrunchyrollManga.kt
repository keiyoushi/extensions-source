package eu.kanade.tachiyomi.extension.en.crunchyrollmanga

import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.fetch
import keiyoushi.network.get
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.extractNextJs
import keiyoushi.utils.firstInstance
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.getString
import keiyoushi.utils.parseAs
import keiyoushi.utils.sha512
import keiyoushi.utils.toJsonElement
import kotlinx.serialization.json.JsonElement
import okhttp3.Credentials
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.net.URLEncoder
import kotlin.io.encoding.Base64
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlin.uuid.Uuid

@Source
abstract class CrunchyrollManga : KeiSource() {
    private val preferences by getPreferencesLazy()
    private val apiUrl get() = "https://$API_HOST/api_web/v2"
    private val loginCookie get() = client.cookieJar.loadForRequest(baseUrl.toHttpUrl()).firstOrNull { it.name == "etp_rt" }?.value
    private val uuid: String by lazy {
        preferences.getString(UUID_PREF, null)
            ?: Uuid.random().toString().also { preferences.edit().putString(UUID_PREF, it).apply() }
    }

    private var token = ""
    private var tokenExpiry = Instant.DISTANT_PAST
    private var tokenCookie: String? = null

    override fun getHomeUrl() = "$baseUrl/manga"

    override fun OkHttpClient.Builder.configureClient() = apply {
        addInterceptor(::authInterceptor)
        addInterceptor(ImageInterceptor())
    }

    override suspend fun getPopularMangaList(page: Int) = getSearchMangaList(page, "", FilterList(SortFilter()))

    override suspend fun getLatestMangaList(page: Int) = getSearchMangaList(page, "", FilterList(SortFilter().apply { state = 1 }))

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val genres = filters.firstInstanceOrNull<GenreFilter>()?.values.orEmpty()
        val sort = filters.firstInstance<SortFilter>().value
        val url = "$apiUrl/title/get_title_list".toHttpUrl().newBuilder().apply {
            if (query.isNotBlank()) {
                addEncodedQueryParameter("free_word", URLEncoder.encode(query.trim(), Charsets.UTF_8.name()))
                addQueryParameter("page_no", page.toString())
            } else {
                addQueryParameter("sort", sort)
                if (genres.isNotEmpty()) addQueryParameter("filter", genres.joinToString(","))
                addQueryParameter("page_no", page.toString())
                addQueryParameter("limit", PAGE_SIZE.toString())
            }
        }.build()

        val result = client.get(url, Fetch.XHR.from("$baseUrl/manga")).parseAs<ApiResponse<TitleListResult>>().result.titleListInfo
        val mangas = result.titleList.map { it.toSManga() }
        val hasNextPage = result.titleList.size >= PAGE_SIZE
        return MangasPage(mangas, hasNextPage)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga {
        val segments = url.pathSegments
        if (url.host != baseUrl.toHttpUrl().host || segments.size < 3 || segments[0] != "manga" || segments[1] !in listOf("title", "reader")) {
            throw Exception("Unsupported Url")
        }

        return getMangaUpdate(SManga(url = segments[2], title = ""), emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override fun getMangaUrl(manga: SManga) = "$baseUrl/manga/title/${manga.url}"

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val url = "$apiUrl/title/get_title_detail".toHttpUrl().newBuilder()
            .addQueryParameter("title_id", manga.url)
            .addQueryParameter("order", "DESC")
            .build()

        val titleInfo = client.get(url, Fetch.XHR.from(getMangaUrl(manga))).parseAs<ApiResponse<TitleDetailResult>>().result.titleInfo
        val tokenPayload = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT_OPTIONAL).decode(accessToken().split(".")[1])
        val locked = !tokenPayload.decodeToString().parseAs<TokenPayload>().hasMangaAccess
        return SMangaUpdate(titleInfo.toSManga(), titleInfo.toSChapters(locked))
    }

    override fun getChapterUrl(chapter: SChapter) = "$baseUrl/manga/reader/${chapter.memo.getString("title_id")}/${chapter.url}"

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val url = "$apiUrl/reader/prepare_reading".toHttpUrl().newBuilder()
            .addQueryParameter("title_id", chapter.memo.getString("title_id"))
            .addQueryParameter("content_id", chapter.url)
            .build()

        val response = client.get(url, Fetch.XHR.from(getChapterUrl(chapter))).parseAs<ApiResponse<JsonElement>>()
        if (response.status != "success") throw IOException("Log in via WebView and subscribe to Crunchyroll Manga.")
        val info = response.result.parseAs<PrepareReadingResult>().info
        val meta = client.get("${info.contentUrl}viewer-meta.json${info.s}", Fetch.XHR.from(getChapterUrl(chapter))).parseAs<ViewerMeta>()
        return meta.pages.mapIndexed { index, page ->
            Page(index, imageUrl = "${info.contentUrl}${page.src}${info.s}#${info.d}:${page.key}")
        }
    }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement = client.get("$baseUrl/manga/mangas/popularity", Fetch.DOCUMENT)
        .extractNextJs<SettingListInfo>()!!
        .filterList.genre
        .toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList {
        val genres = data?.parseAs<List<GenreOption>>() ?: return FilterList(SortFilter())
        return FilterList(
            SortFilter(),
            GenreFilter(genres.map { it.label to it.value }),
        )
    }

    private fun authInterceptor(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.url.host != API_HOST && request.url.host != CONTENTS_HOST) return chain.proceed(request)
        return chain.proceed(request.signed(accessToken()))
    }

    private fun Request.signed(accessToken: String): Request {
        val timestamp = Clock.System.now().epochSeconds.toString()
        val builder = newBuilder()
            .header("Authorization", "Bearer $accessToken")
            .header("X-UUID", uuid)
            .header("X-TIMESTAMP", timestamp)
            .header("Origin", baseUrl)

        if (url.host == API_HOST) {
            val pathAndQuery = url.encodedPath + (url.encodedQuery?.let { "?$it" } ?: "")
            builder
                .header("X-API-KEY", (pathAndQuery + timestamp + API_SALT + API_SECRET).sha512().toHexString())
                .header("X-UI-LANG", "en-US")
        } else {
            builder.header("X-API-KEY", "-")
        }

        return builder.build()
    }

    @Synchronized
    private fun accessToken(): String {
        val cookie = loginCookie
        if (Clock.System.now() < tokenExpiry && cookie == tokenCookie) return token

        val result = cookie?.let { fetchToken("etp_rt_cookie", CLIENT_ID) }
            ?: fetchToken("client_id", ANONYMOUS_CLIENT_ID)
            ?: throw IOException("Failed to get a Crunchyroll token")

        token = result.accessToken
        tokenExpiry = Clock.System.now() + (result.expiresIn - 30).seconds
        tokenCookie = loginCookie
        return token
    }

    private fun fetchToken(grantType: String, clientId: String): Token? {
        val body = FormBody.Builder()
            .add("grant_type", grantType)
            .add("device_id", uuid)
            .add("device_type", "Chrome on Android")
            .build()

        val request = Request.Builder()
            .url("$baseUrl/auth/v1/token")
            .headers(headers)
            .header("Authorization", Credentials.basic(clientId, ""))
            .post(body)
            .fetch(Fetch.XHR.from("$baseUrl/manga"))
            .build()

        return client.newCall(request).execute().use { if (it.isSuccessful) it.parseAs<Token>() else null }
    }

    companion object {
        private const val API_SALT = "s@!p96xu}0Y0"
        private const val API_SECRET = """>%<]($"!=)\&~[|#"""
        private const val CLIENT_ID = "fqulsd7faq9vicnd95jc"
        private const val ANONYMOUS_CLIENT_ID = "cr_web"
        private const val PAGE_SIZE = 100
        private const val UUID_PREF = "uuid"
    }
}

internal const val API_HOST = "api.manga.crunchyroll.com"
internal const val CONTENTS_HOST = "contents.manga.crunchyroll.com"
