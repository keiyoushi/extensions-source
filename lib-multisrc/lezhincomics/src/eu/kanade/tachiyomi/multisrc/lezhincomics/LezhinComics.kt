package eu.kanade.tachiyomi.multisrc.lezhincomics

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.lib.i18n.Intl
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.asJsoup
import keiyoushi.utils.extractNextJs
import keiyoushi.utils.firstInstance
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import okhttp3.CacheControl
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

abstract class LezhinComics :
    KeiSource(),
    ConfigurableSource {

    /** The catalogue the site's API answers with, such as `ko-KR`; without it every domain gets the Korean one. */
    protected abstract val locale: String

    private val intl = Intl(
        language = lang,
        baseLanguage = "en",
        availableLanguages = setOf("en", "ko"),
        classLoader = this::class.java.classLoader!!,
    )

    /** The lists only this site has, by name. */
    protected open val ownLists: List<Pair<String, SiteList>> get() = emptyList()

    private val lists get() = listOf(
        intl["list_ranking"] to POPULAR,
        intl["list_ranking_new"] to SiteList("ranking", "rankType" to "realtime", "filter" to "new"),
        intl["list_ranking_event"] to SiteList("ranking", "rankType" to "realtime", "filter" to "event"),
        intl["list_original"] to LATEST,
        intl["list_new"] to SiteList("weekday", "filter" to "new"),
        intl["list_mon"] to SiteList("weekday", "filter" to "mon"),
        intl["list_tue"] to SiteList("weekday", "filter" to "tue"),
        intl["list_wed"] to SiteList("weekday", "filter" to "wed"),
        intl["list_thu"] to SiteList("weekday", "filter" to "thu"),
        intl["list_fri"] to SiteList("weekday", "filter" to "fri"),
        intl["list_sat"] to SiteList("weekday", "filter" to "sat"),
        intl["list_sun"] to SiteList("weekday", "filter" to "sun"),
        intl["list_day_10"] to SiteList("weekday", "filter" to "day_10"),
        intl["list_completed"] to SiteList("weekday", "filter" to "completed"),
        intl["list_free"] to SiteList("free"),
        *ownLists.toTypedArray(),
        intl["list_genre_popular"] to SiteList("menu", "menu" to "genreplus", "order" to "popular"),
        intl["list_genre_new"] to SiteList("menu", "menu" to "genreplus", "order" to "new"),
    )

    private val preferences by getPreferencesLazy()

    private val apiUrl get() = baseUrl.toHttpUrl().newBuilder().addPathSegments("lz-api/v2/").build()

    private val baseUrlHost get() = baseUrl.toHttpUrl().host

    override fun OkHttpClient.Builder.configureClient() = rateLimit(2) { it.host == baseUrlHost }
        .addInterceptor(::pageInterceptor)

    override suspend fun getPopularMangaList(page: Int): MangasPage = browse(POPULAR, page)

    override suspend fun getLatestMangaList(page: Int): MangasPage = browse(LATEST, page)

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val completedOnly = filters.firstInstance<CompletedFilter>().state
        if (query.isNotBlank()) return search(page, query.trim(), completedOnly)
        return browse(filters.firstInstance<ListFilter>().selected, page, filters.firstInstanceOrNull<GenreFilter>()?.selected.orEmpty(), completedOnly)
    }

    private suspend fun browse(list: SiteList, page: Int, genre: String = "", completedOnly: Boolean = false): MangasPage {
        val ranking = list.path == "ranking"
        val url = apiUrl.newBuilder().addPathSegment("content-list").addPathSegment(list.path).apply {
            list.params.forEach { (key, value) -> addQueryParameter(key, value) }
            if (ranking || list.path == "menu") addQueryParameter("genres", genre)
            if (list.path == "menu" && completedOnly) addQueryParameter("state", "completed")
            // The site's ranking page shows one list of up to 100
            if (ranking) {
                addQueryParameter("limit", "100")
            } else {
                addQueryParameter("offset", ((page - 1) * PAGE_SIZE).toString())
                addQueryParameter("limit", PAGE_SIZE.toString())
            }
        }.build()
        val result = client.get(url, apiHeaders, Fetch.XHR).parseAs<ListDto<ContentDto>>()
        return MangasPage(result.data.map { it.toSManga() }, !ranking && result.hasNext)
    }

    private val showAdult get() = preferences.getBoolean(PREF_SHOW_ADULT, false)

    private val apiHeaders get() = headersBuilder().apply {
        set("X-LZ-Locale", locale)
        // What the site's client sends once adult mode is on: 2 lists every series, 1 adult series only
        if (showAdult) {
            set("x-lz-adult", "2")
            set("x-lz-allowadult", "true")
        }
    }.build()

    // Where the next page of a search starts: pages skip adult series unless shown, so they take a varying number of results
    private val searchOffsets = ConcurrentHashMap<Triple<String, Boolean, Int>, Int>()

    // Search lists adult series, which open only after an adult-verified login, whatever the headers
    private suspend fun search(page: Int, query: String, completedOnly: Boolean): MangasPage {
        var offset = searchOffsets[Triple(query, completedOnly, page)] ?: ((page - 1) * SEARCH_SIZE)
        val mangas = mutableListOf<SManga>()
        var hasNextPage: Boolean
        do {
            val url = apiUrl.newBuilder().addPathSegment("advanced-search")
                .addQueryParameter("q", query)
                .addQueryParameter("t", "all")
                .addQueryParameter("order", "popular")
                .apply { if (completedOnly) addQueryParameter("state", "completed") }
                .addQueryParameter("offset", offset.toString())
                .addQueryParameter("limit", SEARCH_SIZE.toString())
                .build()
            val list = client.get(url, apiHeaders, Fetch.XHR.from("/$lang/search")).parseAs<ListDto<ContentDto>>()
            offset += list.data.size
            mangas += list.data.filter { showAdult || !it.adult }.map { it.toSManga() }
            hasNextPage = list.hasNext && list.data.isNotEmpty()
        } while (mangas.size < PAGE_SIZE / 2 && hasNextPage)
        searchOffsets[Triple(query, completedOnly, page + 1)] = offset
        return MangasPage(mangas, hasNextPage)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        val segments = url.pathSegments
        if (url.topPrivateDomain() != baseUrl.toHttpUrl().topPrivateDomain() || segments.getOrNull(0) != lang || segments.getOrNull(1) != "comic") return null
        val alias = segments.getOrNull(2)?.ifEmpty { null } ?: return null
        return getMangaUpdate(SManga(url = alias, title = ""), emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val comic = comicPage(manga)
        return SMangaUpdate(
            comic.toSManga(manga.url, intl),
            comic.toSChapters(
                manga.url,
                intl,
                signedIn = sessionCookie(REFRESH_TOKEN_COOKIE) != null,
                showLocked = preferences.getBoolean(PREF_SHOW_LOCKED, false),
            ),
        )
    }

    private suspend fun comicPage(manga: SManga): ComicPageDto = withSession({ it == null }) {
        val response = client.get(getMangaUrl(manga), Fetch.DOCUMENT)
        // Adult series redirect to the login or adult verification page
        if (response.request.url.pathSegments.getOrNull(1) == "comic") {
            response.extractNextJs<ComicPageDto>() ?: throw Exception(intl["series_unavailable"])
        } else {
            response.close()
            null
        }
    } ?: throw Exception(intl["adult_login_required"])

    override fun getMangaUrl(manga: SManga): String = baseUrl.toHttpUrl().newBuilder()
        .addPathSegment(lang)
        .addPathSegment("comic")
        .addPathSegment(manga.url)
        .build()
        .toString()

    override fun getChapterUrl(chapter: SChapter): String = baseUrl.toHttpUrl().newBuilder()
        .addPathSegment(lang)
        .addPathSegment("comic")
        .addPathSegments(chapter.url)
        .build()
        .toString()

    override val supportsRelatedMangas = true

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> = comicPage(manga).related()

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val viewer = viewer(chapter) ?: return emptyList()
        val episode = viewer.state.episode
        val media = viewer.state.media
        return media.scrollView.ifEmpty { media.pageView }
            .filter { it.cutType == null || it.cutType == "contents" }
            .mapIndexed { index, cut ->
                val url = IMAGE_URL.toHttpUrl().newBuilder()
                    .addPathSegments(cut.path.removePrefix("/") + ".webp")
                    .addQueryParameter("purchased", viewer.permission.isCollected.toString())
                    .addQueryParameter("q", QUALITY)
                    .addQueryParameter("updated", episode.updatedAt.toString())
                    .sign(viewer.signature)
                    // "<chapter url>[,<shuffle seed>]"
                    .fragment(listOfNotNull(chapter.url, episode.id.takeIf { media.imageShuffle && !cut.isGif }).joinToString(","))
                    .build()
                Page(index, imageUrl = url.toString())
            }
    }

    private class Viewer(val state: ViewerStateDto, val permission: PermissionDto, val signature: SignedUrlDto)

    private class ViewerPage(val viewer: Viewer?, val error: ErrorDto?)

    // The viewer page is rendered with the session cookies of the WebView login; null for a paid episode
    private suspend fun viewer(chapter: SChapter): Viewer? {
        val page = withSession({ it.error?.code == LOGIN_REQUIRED }) {
            client.get(getChapterUrl(chapter), Fetch.DOCUMENT, cacheControl = CacheControl.FORCE_NETWORK).viewerPage()
        }
        page.viewer?.let { return it }
        return when (page.error?.code) {
            PAYMENT_REQUIRED -> null
            LOGIN_REQUIRED -> throw Exception(intl["login_required"])
            null -> throw Exception(intl["episode_unavailable"])
            else -> throw Exception(page.error.description.substringAfter("] "))
        }
    }

    private fun Response.viewerPage(): ViewerPage {
        val document = asJsoup()
        val state = document.extractNextJs<ViewerStateDto>()
        val permission = document.extractNextJs<PermissionDto> { it is JsonObject && "isCollected" in it && "firstCheckType" in it }
        val signature = document.extractNextJs<SignedUrlDto>()
        if (state != null && permission != null && signature != null) return ViewerPage(Viewer(state, permission, signature), null)
        val error = document.extractNextJs<ErrorDto> { it is JsonObject && (it["code"] as? JsonPrimitive)?.intOrNull?.let { code -> code < 0 } == true }
        return ViewerPage(null, error)
    }

    private fun sessionCookie(name: String) = client.cookieJar.loadForRequest(baseUrl.toHttpUrl()).firstOrNull { it.name == name }?.value

    // Fetches a page again when it asks to log in and the session could be renewed
    private suspend fun <T> withSession(asksLogin: (T) -> Boolean, fetch: suspend () -> T): T {
        val accessToken = sessionCookie(ACCESS_TOKEN_COOKIE)
        val page = fetch()
        return if (asksLogin(page) && refreshSession(accessToken)) fetch() else page
    }

    private val sessionLock = Mutex()

    // The access token cookie lasts a day; the site renews it with the refresh token cookie
    private suspend fun refreshSession(failedAccessToken: String?): Boolean = sessionLock.withLock {
        // Renewed meanwhile by another call
        if (sessionCookie(ACCESS_TOKEN_COOKIE) != failedAccessToken) return@withLock true
        val hasRefreshToken = sessionCookie(REFRESH_TOKEN_COOKIE) != null
        if (hasRefreshToken) {
            val url = baseUrl.toHttpUrl().newBuilder()
                .addPathSegments("api/authentication/refresh-token")
                .addQueryParameter("redirect", "/$lang")
                .build()
            client.get(url, Fetch.DOCUMENT, cacheControl = CacheControl.FORCE_NETWORK, ensureSuccess = false).close()
        }
        hasRefreshToken
    }

    private fun HttpUrl.Builder.sign(signature: SignedUrlDto) = setQueryParameter("Policy", signature.policy)
        .setQueryParameter("Signature", signature.signature)
        .setQueryParameter("Key-Pair-Id", signature.keyPairId)

    private val signatureLock = Mutex()

    private var lastSignature: Pair<String, SignedUrlDto>? = null

    // Concurrent page loads of one episode share the fresh signature
    private fun freshSignature(chapter: String, expiredPolicy: String?): SignedUrlDto = runBlocking {
        signatureLock.withLock {
            lastSignature?.takeIf { it.first == chapter && it.second.policy != expiredPolicy }?.second
                ?: (viewer(SChapter(url = chapter, name = "")) ?: throw Exception(intl["purchase_required"])).signature.also { lastSignature = chapter to it }
        }
    }

    // Signed image urls expire after 5 minutes; the app keeps page urls in its page list cache
    private fun pageInterceptor(chain: Interceptor.Chain): Response {
        var request = chain.request()
        if (request.url.host != IMAGE_HOST) return chain.proceed(request)
        val fragment = request.url.fragment?.split(',') ?: return chain.proceed(request)
        val shuffleKey = fragment.getOrNull(1)?.toLongOrNull()
        var response = chain.proceed(request)
        if (response.code == 403) {
            response.close()
            val signature = try {
                freshSignature(fragment[0], request.url.queryParameter("Policy"))
            } catch (e: Exception) {
                throw e as? IOException ?: IOException(e.message, e)
            }
            request = request.newBuilder().url(request.url.newBuilder().sign(signature).build()).build()
            response = chain.proceed(request)
        }
        if (shuffleKey == null || !response.isSuccessful) return response
        return unshuffle(response, shuffleKey)
    }

    private fun unshuffle(response: Response, seed: Long): Response {
        val shuffled = response.body.byteStream().use(BitmapFactory::decodeStream)
            ?: throw IOException(intl["image_failed"])
        val page = Unshuffler.unshuffle(shuffled, seed)
        shuffled.recycle()
        val buffer = Buffer()
        page.compress(Bitmap.CompressFormat.JPEG, 95, buffer.outputStream())
        page.recycle()
        return response.newBuilder().body(buffer.asResponseBody("image/jpeg".toMediaType())).build()
    }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement = client.get(apiUrl.newBuilder().addPathSegments("genre-list/all").build(), apiHeaders, Fetch.XHR)
        .parseAs<ListDto<GenreDto>>().data
        .toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList {
        val genres = data?.parseAs<List<GenreDto>>()?.filter { showAdult || !it.isAdult }?.map { it.label to it.id }
        return FilterList(
            listOfNotNull(
                ListFilter(intl["list"], lists),
                genres?.let { GenreFilter(intl["genre"], listOf(intl["genre_all"] to "") + it) },
                CompletedFilter(intl["completed_only"]),
            ),
        )
    }

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        SwitchPreferenceCompat(screen.context).apply {
            key = PREF_SHOW_LOCKED
            title = intl["show_locked_title"]
            summary = intl["show_locked_summary"]
            setDefaultValue(false)
        }.also(screen::addPreference)
        SwitchPreferenceCompat(screen.context).apply {
            key = PREF_SHOW_ADULT
            title = intl["show_adult_title"]
            summary = intl["show_adult_summary"]
            setDefaultValue(false)
        }.also(screen::addPreference)
    }

    companion object {
        private const val PAGE_SIZE = 30
        private const val SEARCH_SIZE = 100
        private const val LOGIN_REQUIRED = -62640
        private const val PAYMENT_REQUIRED = -62402
        private const val ACCESS_TOKEN_COOKIE = "_LZ_AT"
        private const val REFRESH_TOKEN_COOKIE = "_LZ_RT"
        private const val IMAGE_HOST = "rcdn.lezhin.com"
        private const val IMAGE_URL = "https://$IMAGE_HOST/v2"
        private const val QUALITY = "40"
        private const val PREF_SHOW_LOCKED = "show_locked"
        private const val PREF_SHOW_ADULT = "show_adult"
        private val POPULAR = SiteList("ranking", "rankType" to "realtime", "filter" to "all")
        private val LATEST = SiteList("weekday", "filter" to "original")
    }
}
