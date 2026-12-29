package eu.kanade.tachiyomi.extension.vi.yurigarden

import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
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
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.comicTypeLanguage
import keiyoushi.utils.cryptoJsDecrypt
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.obj
import keiyoushi.utils.parseAs
import keiyoushi.utils.runWebView
import keiyoushi.utils.stringOrNull
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonElement
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.uuid.Uuid

@Source
abstract class YuriGarden :
    KeiSource(),
    ConfigurableSource {
    private val apiBaseUrl get() = baseUrl.replace("://", "://api.")

    private val apiUrl get() = "$apiBaseUrl/api"

    private val baseHost get() = baseUrl.toHttpUrl().host

    private val apiHost get() = apiBaseUrl.toHttpUrl().host

    private val cdnUrl get() = baseUrl.replace("://", "://cdn.")

    private val preferences by getPreferencesLazy()

    private var cachedAuthToken: String? = null

    private var authChecked = false

    private val authTokenMutex = Mutex()

    private var cachedMangaToken: String? = null

    private var cachedMangaTokenServerFn: String? = null

    private val mangaTokenMutex = Mutex()

    private val mangaTokenServerFnMutex = Mutex()

    override fun OkHttpClient.Builder.configureClient() = apply {
        addInterceptor(authInterceptor())
        addInterceptor(loginRequiredInterceptor())
        addInterceptor(ImageDescrambler())
        rateLimit(15, 1.minutes) { it.host == apiHost }
    }

    private val apiHeaders: Headers
        get() = headersBuilder()
            .set("x-app-origin", "https://yurigarden.com")
            .set("x-custom-lang", "vi")
            .set("Accept", "application/json")
            .build()

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        SwitchPreferenceCompat(screen.context).apply {
            key = prefShowR18
            title = "Hiển thị nội dung R18"
            summary = "Bật để hiển thị truyện có nội dung người lớn (18+)"
            setDefaultValue(prefShowR18Default)
        }.also(screen::addPreference)
    }

    private val allowR18: Boolean
        get() = preferences.getBoolean(prefShowR18, prefShowR18Default)

    private fun authInterceptor() = Interceptor { chain ->
        val request = chain.request().newBuilder().apply {
            cachedAuthToken?.let { header("Authorization", "Bearer $it") }
        }.build()
        chain.proceed(request)
    }

    private fun loginRequiredInterceptor() = Interceptor { chain ->
        val response = chain.proceed(chain.request())
        val responseUrl = response.request.url
        val isLoginPage = responseUrl.host == baseHost && responseUrl.encodedPath == "/login"

        if (isLoginPage) {
            cachedAuthToken = null
            authChecked = false
            response.close()
            throw IOException(loginRequiredMessage)
        }
        response
    }

    private suspend fun loadAuthToken() = authTokenMutex.withLock {
        if (authChecked) return@withLock
        cachedAuthToken = readApiAccessTokenOrNull()
        authChecked = true
    }

    private suspend fun refreshAuthToken(staleToken: String?): Boolean = authTokenMutex.withLock {
        if (cachedAuthToken != staleToken && !cachedAuthToken.isNullOrBlank()) return@withLock true

        val refreshedToken = readApiAccessTokenOrNull(staleToken)
        cachedAuthToken = refreshedToken
        authChecked = true
        !refreshedToken.isNullOrBlank() && refreshedToken != staleToken
    }

    // A WebView timeout must not fail every request: treat it as logged out, re-armed on a 401 by refreshAuthToken
    private suspend fun readApiAccessTokenOrNull(staleToken: String? = null): String? = try {
        readApiAccessToken(staleToken)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private suspend fun authenticatedGet(url: HttpUrl): Response {
        loadAuthToken()
        val staleToken = cachedAuthToken?.takeIf(String::isNotBlank)
            ?: throw IOException(loginRequiredMessage)
        val response = client.get(url, apiHeaders, Fetch.XHR)
        if (response.code != 401) return response

        response.close()
        if (!refreshAuthToken(staleToken)) throw IOException(loginRequiredMessage)

        return client.get(url, apiHeaders, Fetch.XHR).also { retryResponse ->
            if (retryResponse.code == 401) {
                cachedAuthToken = null
                authChecked = false
                retryResponse.close()
                throw IOException(loginRequiredMessage)
            }
        }
    }

    private suspend fun authenticatedGet(url: String): Response = authenticatedGet(url.toHttpUrl())

    private suspend fun readApiAccessToken(staleToken: String? = null): String? {
        val bridgeName = Uuid.random().toHexString()
            .map { if (it in '0'..'9') 'g' + (it - '0') else it }
            .joinToString("")
        val readAuthTokenScript = javaClass.getResource("/assets/read_auth_token.js")?.readText()
            ?: throw IllegalStateException("read_auth_token.js not found in assets")
        val script = "($readAuthTokenScript)(window.$bridgeName)"

        return runWebView(timeout = 10.seconds) {
            webMessageBridge(bridgeName, setOf(baseUrl)) { value ->
                if (staleToken == null) {
                    resolve(value.ifBlank { null })
                } else if (value.isNotBlank() && value != staleToken) {
                    resolve(value)
                }
            }
            if (staleToken == null) {
                onPageFinished {
                    evaluateJs(script)
                }
                loadData(baseUrl, "")
            } else {
                poll(1.seconds) {
                    evaluateJs(script)
                }
                loadUrl(baseUrl)
            }
        }
    }

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        loadAuthToken()
        val requestUrl = "$apiUrl/comics/rank/trending".toHttpUrl().newBuilder()
            .addQueryParameter("viewType", "view")
            .addQueryParameter("trendingType", "day")
            .addQueryParameter("r18", allowR18.toString())
            .build()

        val result = authenticatedGet(requestUrl).parseAs<List<TrendingComic>>()

        val mangaList = result.map { comic ->
            SManga(
                url = "/comic/${comic.id}",
                title = comic.title,
                thumbnailUrl = comic.image.takeIf(String::isNotBlank)?.toThumbnailUrl(),
            )
        }

        val hasNextPage = false // The trending endpoint does not support pagination

        return MangasPage(mangaList, hasNextPage)
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        loadAuthToken()
        val requestUrl = "$apiUrl/comics".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())
            .addQueryParameter("limit", limit.toString())
            .addQueryParameter("r18", allowR18.toString())
            .addQueryParameter("full", "true")
            .build()

        val result = authenticatedGet(requestUrl).parseAs<ComicsResponse>()

        val mangaList = result.comics.map { comic ->
            SManga(
                url = "/comic/${comic.id}",
                title = comic.title,
                thumbnailUrl = comic.thumbnail?.toThumbnailUrl(),
            )
        }

        val hasNextPage = result.totalPages > page

        return MangasPage(mangaList, hasNextPage)
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        loadAuthToken()
        val requestUrl = "$apiUrl/comics".toHttpUrl().newBuilder().apply {
            addQueryParameter("page", page.toString())
            addQueryParameter("limit", limit.toString())
            addQueryParameter("allowR18", allowR18.toString())
            addQueryParameter("full", "true")

            setQueryParameter("searchBy", "title,anotherNames")

            if (query.isNotBlank()) {
                addQueryParameter("search", query)
            }

            filters.forEach { filter ->
                when (filter) {
                    is StatusFilter -> {
                        if (filter.slug.isNotEmpty()) {
                            addQueryParameter("status", filter.slug)
                        }
                    }
                    is SortFilter -> {
                        addQueryParameter("sort", filter.slug)
                    }
                    is GenreFilter -> {
                        val selected = filter.state
                            .filter { it.state }
                            .joinToString(",") { it.value }
                        if (selected.isNotEmpty()) {
                            addQueryParameter("genre", selected)
                        }
                    }
                    is SearchByFilter -> {
                        val selected = filter.state
                            .filter { it.state }
                            .joinToString(",") { it.value }
                        if (selected.isNotEmpty()) {
                            setQueryParameter("searchBy", selected)
                        }
                    }
                    else -> {}
                }
            }
        }.build()

        val result = authenticatedGet(requestUrl).parseAs<ComicsResponse>()
        val mangaList = result.comics.map { comic ->
            SManga(
                url = "/comic/${comic.id}",
                title = comic.title,
                thumbnailUrl = comic.thumbnail?.toThumbnailUrl(),
            )
        }
        return MangasPage(mangaList, result.totalPages > page)
    }

    private fun mangaId(manga: SManga): String = baseUrl.toHttpUrl().resolve(manga.url)!!.pathSegments.last()

    private fun ComicDetail.toSManga() = SManga(
        url = "/comic/$id",
        title = title,
        altTitles = anotherNames.orEmpty().map { it.trim() }.filter { it.isNotEmpty() && it != title }.distinct(),
        thumbnailUrl = thumbnail?.toThumbnailUrl(),
        author = authors.joinToString { it.name },
        artist = artists.orEmpty().joinToString { it.name }.takeIf { it.isNotBlank() },
        status = when (this.status) {
            "ongoing" -> SManga.Status.ONGOING
            "completed" -> SManga.Status.COMPLETED
            "hiatus" -> SManga.Status.ON_HIATUS
            "canceled", "cancelled" -> SManga.Status.CANCELLED
            else -> SManga.Status.UNKNOWN
        },
        originalLanguage = genres.firstNotNullOfOrNull { comicTypeLanguage(it) },
        contentRating = if (r18 == true || genres.any { it in adultGenres }) SManga.ContentRating.Adults else null,
        description = MarkdownDescription.Builder()
            .description(description)
            .build(),
        genres = genres,
        stats = SManga.Stats(
            views = views,
            likes = likes,
            followers = bookmarks,
        ),
        extraInfo = buildList {
            add(
                SManga.ExtraInfo(
                    "Nhóm dịch",
                    groups.orEmpty().flatMap { it.teams }.map { it.name }.filter { it.isNotBlank() }.distinct(),
                ),
            )
            updatedAt?.let { timestamp ->
                add(SManga.ExtraInfo("Cập nhật", dateFormatter.format(Instant.ofEpochMilli(timestamp))))
            }
        },
        initialized = true,
    )

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseHost || url.pathSegments.firstOrNull() != "comic") return null
        val comicId = url.pathSegments.getOrNull(1)?.takeIf(String::isNotBlank) ?: return null
        loadAuthToken()
        return authenticatedGet("$apiUrl/comics/$comicId")
            .parseAs<ComicDetail>()
            .toSManga()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        loadAuthToken()
        val comicId = mangaId(manga)

        return SMangaUpdate(
            manga = {
                if (fetchDetails) {
                    authenticatedGet("$apiUrl/comics/$comicId").parseAs<ComicDetail>().toSManga()
                } else {
                    manga
                }
            },
            chapters = {
                if (fetchChapters) {
                    authenticatedGet("$apiUrl/chapters/comic/$comicId")
                        .parseAs<List<ChapterData>>()
                        .toSChapters(comicId)
                } else {
                    chapters
                }
            },
        )
    }

    private fun chapterId(chapter: SChapter): String = baseUrl.toHttpUrl().resolve(chapter.url)!!.pathSegments.last()

    private fun List<ChapterData>.toSChapters(comicId: String): List<SChapter> = this
        .sortedWith(
            compareByDescending<ChapterData> { it.order }
                .thenByDescending { it.id },
        )
        .map { chapter ->
            SChapter(
                url = "/comic/$comicId/${chapter.id}",
                name = buildString {
                    if (chapter.volume != null) {
                        append("Vol.${chapter.volume.toBigDecimal().stripTrailingZeros().toPlainString()} ")
                    }
                    if (chapter.order < 0) {
                        append("Oneshot")
                    } else {
                        append("Ch.${chapter.order.toBigDecimal().stripTrailingZeros().toPlainString()}")
                    }
                    if (chapter.name.isNotEmpty()) append(": ${chapter.name}")
                },
                number = chapter.order,
                scanlators = listOfNotNull(chapter.team?.name),
                dateUpload = chapter.publishedAt,
            )
        }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        loadAuthToken()
        val response = authenticatedGet("$apiUrl/chapters/pages/${chapterId(chapter)}")
        val result = decryptIfNeeded(response)

        return result.pages.mapIndexed { index, page ->
            val rawUrl = page.url.replace("_credit", "").trimStart('/')

            if (rawUrl.startsWith("comics/") || rawUrl.startsWith("teams/")) {
                val key = page.key
                val url = "$cdnUrl/storage/v1/object/public/yuri-garden-store/$rawUrl"
                    .toHttpUrl().newBuilder().apply {
                        if (!key.isNullOrEmpty()) {
                            fragment("KEY=$key")
                        }
                    }.build().toString()
                Page(index, imageUrl = url)
            } else {
                val url = rawUrl.toHttpUrlOrNull()?.toString() ?: rawUrl
                Page(index, imageUrl = url)
            }
        }
    }

    private suspend fun decryptIfNeeded(response: Response): ChapterDetail {
        val body = response.parseAs<JsonElement>()

        return if ("encrypted" in body.obj) {
            val encrypted = body.parseAs<EncryptedResponse>()
            if (encrypted.encrypted && !encrypted.data.isNullOrEmpty()) {
                decryptChapterDetail(encrypted.data)
            } else {
                body.parseAs()
            }
        } else {
            body.parseAs()
        }
    }

    private suspend fun decryptChapterDetail(data: String): ChapterDetail {
        val token = getMangaToken(forceRefresh = false)
        return try {
            data.cryptoJsDecrypt(token).parseAs<ChapterDetail>()
        } catch (_: Exception) {
            cachedMangaToken = null
            val refreshedToken = getMangaToken(forceRefresh = true)
            data.cryptoJsDecrypt(refreshedToken).parseAs<ChapterDetail>()
        }
    }

    private suspend fun getMangaToken(forceRefresh: Boolean): String = mangaTokenMutex.withLock {
        if (!forceRefresh) cachedMangaToken?.let { return@withLock it }

        val headers = headersBuilder()
            .set("Accept", "application/json")
            .set("x-tsr-serverFn", "true")
            .build()

        val token = client
            .get("$baseUrl/_serverFn/${getMangaTokenServerFn()}", headers, Fetch.XHR)
            .parseAs<ServerFnNode>()
            .let { extractServerFnValue(it, "token") }
            ?: throw IOException("Không lấy được khóa giải mã chương")

        cachedMangaToken = token
        token
    }

    private suspend fun getMangaTokenServerFn(): String = mangaTokenServerFnMutex.withLock {
        cachedMangaTokenServerFn?.let { return@withLock it }

        val html = client.get(baseUrl, headers, Fetch.DOCUMENT).use { it.body.string() }

        val scriptUrls = buildList {
            addAll(moduleScriptRegex.findAll(html).map { it.groupValues[1] }.toList())
            addAll(assetScriptRegex.findAll(html).map { it.groupValues[1] }.toList())
        }
            .mapNotNull { it.toHttpUrlOrNull() ?: "$baseUrl$it".toHttpUrlOrNull() }
            .filter { it.host == baseHost }
            .distinct()
            .take(maxScriptBundles)
        if (scriptUrls.isEmpty()) throw IOException("Không tìm thấy bundle chính")

        val serverFn = scriptUrls.firstNotNullOfOrNull { scriptUrl ->
            val body = client.get(scriptUrl, headers, Fetch.SCRIPT).use { it.body.string() }
            val routeIndex = body.indexOf(chapterRoutePath)
            val searchBody = if (routeIndex > 0) {
                body.substring(0, routeIndex).takeLast(20_000)
            } else {
                body
            }
            serverFnRegex.findAll(searchBody).lastOrNull()?.groupValues?.get(1)
        } ?: throw IOException("Không tìm thấy khóa server function")

        cachedMangaTokenServerFn = serverFn
        serverFn
    }

    private fun extractServerFnValue(node: ServerFnNode, key: String): String? {
        val props = node.p ?: return null
        val index = props.k.indexOf(key)
        if (index >= 0) {
            props.v.getOrNull(index)?.s?.stringOrNull?.let { return it }
        }

        return props.v.firstNotNullOfOrNull { extractServerFnValue(it, key) }
    }

    override val supportsFilterFetching get() = true

    override suspend fun fetchFilterData(): JsonElement = client
        .get("$apiBaseUrl/resources/systems_vi.json", apiHeaders, Fetch.XHR)
        .parseAs()

    override fun getFilterList(data: JsonElement?): FilterList {
        val genres = data
            ?.parseAs<SystemResources>()
            ?.genres
            ?.values
            ?.map { it.name to it.slug }
            .orEmpty()

        return getFilters(genres)
    }

    override val supportsRelatedMangas get() = true

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> {
        loadAuthToken()
        val result = authenticatedGet("$apiUrl/comics/related/${mangaId(manga)}")
            .parseAs<List<Comic>>()

        return result.map { comic ->
            SManga(
                url = "/comic/${comic.id}",
                title = comic.title,
                thumbnailUrl = comic.thumbnail?.toThumbnailUrl(),
            )
        }
    }

    private fun String.toThumbnailUrl(): String = if (startsWith("http")) this else "$cdnUrl/storage/v1/object/public/yuri-garden-store/${trimStart('/')}"

    private val limit = 15
    private val adultGenres = setOf("adult", "smut", "nsfw")
    private val dateFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy").withZone(ZoneId.of("Asia/Ho_Chi_Minh"))
    private val chapterRoutePath = "/comic/\$comicId/\$chapterId/"
    private val loginRequiredMessage = "Nguồn này cần đăng nhập bằng webview để xem"
    private val prefShowR18 = "pref_show_r18"
    private val prefShowR18Default = false

    private val moduleScriptRegex = Regex("""<script[^>]+type="module"[^>]+src="([^"]+\.js)["]""")
    private val assetScriptRegex = Regex("""<(?:script|link)[^>]+(?:src|href)="([^"]*/assets/[^"]+\.js)["]""")
    private val serverFnRegex = Regex(
        """(?:const|let|var)\s+[A-Za-z_$][\w$]*\s*=\s*[A-Za-z_$][\w$]*\(\{method:"GET"\}\)\.handler\([A-Za-z_$][\w$]*\("([A-Za-z0-9]+)"\)\)""",
    )
    private val maxScriptBundles = 5
}
