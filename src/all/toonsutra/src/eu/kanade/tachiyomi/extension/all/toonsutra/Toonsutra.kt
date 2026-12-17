package eu.kanade.tachiyomi.extension.all.toonsutra

import android.content.SharedPreferences
import android.util.Base64
import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.lib.i18n.Intl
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
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.get
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.intOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.runWebView
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.toJsonRequestBody
import keiyoushi.utils.toJsonString
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import java.util.UUID
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

@Source
abstract class Toonsutra :
    KeiSource(),
    ConfigurableSource {

    override val altTitlesHeading get() = intl["alt_titles"]

    private val preferences: SharedPreferences by getPreferencesLazy()

    private val intl = Intl(
        language = lang,
        baseLanguage = "en",
        availableLanguages = SITE_LANGUAGES.map { it.lang }.toSet(),
        classLoader = this::class.java.classLoader!!,
    )

    private val languageId get() = SITE_LANGUAGES.first { it.lang == lang }.id

    private val apiHost get() = "api." + baseUrl.toHttpUrl().topPrivateDomain()

    private val apiUrl get() = "https://$apiHost/api".toHttpUrl()

    override fun OkHttpClient.Builder.configureClient() = rateLimit(3) { it.host == apiHost }

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        if (page > 1) return getLatestMangaList(page)
        val url = apiUrl.newBuilder()
            .addPathSegments("v4.0/comic/get-editor-setting-list")
            .addQueryParameter("filter[language_id]", languageId.toString())
            .build()
        val mangas = api<DataDto<EditorSectionListDto>>(url).data.list
            .flatMap { it.comics }
            .distinctBy { it.id }
            .map { it.toSManga() }
        // The site features nothing for some languages: their home is the catalogue
        if (mangas.isEmpty()) return getLatestMangaList(page)
        return MangasPage(mangas, false)
    }

    override suspend fun getLatestMangaList(page: Int) = getSearchMangaList(page, "", FilterList())

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = apiUrl.newBuilder().apply {
            addPathSegments("v3.0/mobile-app/comic")
            if (query.isNotEmpty()) addQueryParameter("search[text]", query)
            addQueryParameter("filter[language_id]", languageId.toString())
            filters.firstInstanceOrNull<GenreFilter>()?.selected?.let { addQueryParameter("filter[genre_id]", it) }
            addQueryParameter("offset", ((page - 1) * PAGE_SIZE).toString())
            addQueryParameter("limit", PAGE_SIZE.toString())
        }.build()
        val result = api<ListResultDto<ComicDto>>(url).result
        return MangasPage(result.list.map { it.toSManga() }, page * PAGE_SIZE < result.count)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host.removePrefix("www.") != baseUrl.toHttpUrl().host.removePrefix("www.")) return null
        val segments = url.pathSegments
        val id = when (segments.firstOrNull()) {
            "comic" -> segments.getOrNull(1)
            else -> segments.getOrNull(2)
        }?.toIntOrNull() ?: return null
        val comic = fetchComic(id) ?: return null
        if (comic.languageId != languageId) return null
        return fetchDetails(comic).apply { initialized = true }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        // A manual refresh picks up a login (or logout) made in the WebView since; a library update reads it once a minute at most
        if (fetchDetails && fetchChapters) {
            sessionLock.withLock {
                if (webViewReadAt?.let { it.elapsedNow() < 1.minutes } != true) webViewSession()?.let { currentSession = it }
            }
        }
        return SMangaUpdate(
            manga = { if (fetchDetails) fetchDetails(fetchComic(manga.comicId) ?: throw Exception(intl["removed"])).apply { url = manga.url } else manga },
            chapters = { if (fetchChapters) fetchChapters(manga) else chapters },
        )
    }

    // v3 has the status, publisher and rating; only v4 has the full description and the paid count
    private suspend fun fetchDetails(comic: ComicDto): SManga = coroutineScope {
        val details = async {
            val url = apiUrl.newBuilder()
                .addPathSegments("v4.0/comic/user-comic")
                .addPathSegment(comic.id.toString())
                .addQueryParameter("comic_id", comic.id.toString())
                .build()
            api<DataDto<UserComicDataDto>>(url).data
        }
        val editions = async {
            val url = apiUrl.newBuilder()
                .addPathSegments("v2.0/appUser/comic-language")
                .addPathSegment(comic.id.toString())
                .build()
            api<EditionsDto>(url).result.filter { it.comicId != comic.id }
        }
        comic.toSManga().apply {
            val full = details.await()
            description = MarkdownDescription.Builder()
                .info(intl.format("episodes", comic.episodes), full.paidEpisodes.takeIf { it > 0 }?.let { intl.format("paid_episodes", it) })
                .description(full.description)
                .links(editions.await().map { it.language to baseUrl.toHttpUrl().newBuilder().encodedPath(comicPath(it.languageId, comic.englishAlias ?: comic.name, it.comicId)).build().toString() }, intl["editions"])
                .build()
            rating = SManga.Rating.of(comic.rating?.toDoubleOrNull()?.takeIf { it > 0 }, max = 5)
            extraInfo = listOf(SManga.ExtraInfo(intl["publisher"], comic.publisher))
            altTitles = listOfNotNull(comic.englishAlias?.takeIf { it != title })
        }
    }

    // Null for a comic the site has removed
    private suspend fun fetchComic(id: Int): ComicDto? {
        val url = apiUrl.newBuilder()
            .addPathSegments("v3.0/mobile-app/comic")
            .addQueryParameter("filter[comic_id]", id.toString())
            .build()
        return api<ListResultDto<ComicDto>>(url).result.list.firstOrNull()
    }

    private suspend fun fetchChapters(manga: SManga): List<SChapter> = coroutineScope {
        // Unlike the comic list, offset here is a page number; and the api ignores order_by=desc
        fun chapterPage(page: Int) = apiUrl.newBuilder()
            .addPathSegments("v3.0/mobile-app/chapter")
            .addQueryParameter("filter[comic_id]", manga.comicId.toString())
            .addQueryParameter("offset", page.toString())
            .addQueryParameter("limit", CHAPTER_PAGE_SIZE.toString())
            .addQueryParameter("order_by", "asc")
            .addQueryParameter("sort_by", "sequence_number")
            .build()

        val first = api<ListResultDto<ChapterDto>>(chapterPage(1)).result
        val rest = (2..first.pageCount)
            .map { async { api<ListResultDto<ChapterDto>>(chapterPage(it)).result.list } }
            .awaitAll()
        val showLocked = preferences.getBoolean(PREF_SHOW_LOCKED, false)
        (first.list + rest.flatten())
            .filter { showLocked || !it.locked }
            .map { it.toSChapter(manga.url) }
            .reversed()
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val chapterId = getChapterUrl(chapter).toHttpUrl().pathSegments.last()
        val images = mutableListOf<SplitImageDto>()
        do {
            val url = apiUrl.newBuilder()
                .addPathSegments("v4.0/chapter/get-split-images")
                .addPathSegment(chapterId)
                .addQueryParameter("offset", images.size.toString())
                .addQueryParameter("limit", IMAGE_PAGE_SIZE.toString())
                .addQueryParameter("first_offset_started_from", "0")
                .build()
            // Null for a paid episode the account hasn't unlocked
            val result = apiJson(url, recheckLogin = true)?.parseAs<DataDto<SplitImageListDto>>()?.data ?: return emptyList()
            images += result.list
        } while (result.list.isNotEmpty() && images.size < result.count)
        return images.mapIndexed { index, image -> Page(index, imageUrl = image.url) }
    }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement = api<DataDto<GenreListDto>>(apiUrl.newBuilder().addPathSegments("v4.0/comic/genre").build())
        .data.list
        .map { it.name to it.id.toString() }
        .toJsonElement()

    override fun getFilterList(data: JsonElement?) = FilterList(
        buildList<Filter<*>> {
            data?.parseAs<List<Pair<String, String>>>()?.let { add(GenreFilter(intl["genre"], intl["all"], it)) }
        },
    )

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        SwitchPreferenceCompat(screen.context).apply {
            key = PREF_SHOW_LOCKED
            title = intl["pref_show_locked_title"]
            summary = intl["pref_show_locked_summary"]
            setDefaultValue(false)
        }.also(screen::addPreference)
    }

    private suspend inline fun <reified T> api(url: HttpUrl): T = apiJson(url)?.parseAs<T>() ?: throw HttpException(403)

    // The site renews its session on a 401 or a plain-text 403 and tries once more. A JSON 403 refuses the request
    // itself (a paid episode): null, once a login made in the WebView since is tried with [recheckLogin].
    private suspend fun apiJson(url: HttpUrl, recheckLogin: Boolean = false, renewed: Boolean = false): JsonElement? {
        val session = activeSession().let {
            if (!it.expired) return@let it
            renewSession(it, oldApiExpired = false)
            activeSession()
        }
        val response = client.get(url, apiHeaders(session), Fetch.XHR, ensureSuccess = false)
        val isJson = response.header("Content-Type")?.startsWith("application/json") == true
        if (response.code == 403 && isJson) {
            response.close()
            if (!recheckLogin) return null
            val login = sessionLock.withLock { webViewSession()?.takeIf { it != currentSession }?.also { currentSession = it } }
            return login?.let { apiJson(url) }
        }
        if (response.code == 401 || response.code == 403) {
            response.close()
            if (renewed) throw HttpException(response.code)
            renewSession(session, oldApiExpired = false)
            return apiJson(url, recheckLogin, renewed = true)
        }
        if (!response.isSuccessful) {
            response.close()
            throw HttpException(response.code)
        }
        val json = response.parseAs<JsonElement>()
        val status = json["statusCode"]?.intOrNull ?: 200
        // v3 answers an expired token with a 200
        if (status == 401 && !renewed) {
            renewSession(session, oldApiExpired = true)
            return apiJson(url, recheckLogin, renewed = true)
        }
        if (status != 200) throw HttpException(status)
        return json
    }

    private fun apiHeaders(session: Session) = headersBuilder()
        .set("authorization", session.accessToken)
        .set("auth", session.oldApiToken)
        .set("os", "web")
        .build()

    private val sessionLock = Mutex()

    private var currentSession: Session? = null

    private var webViewReadAt: TimeMark? = null

    // The site's session lives in the WebView's localStorage, so a login made there is used here
    private suspend fun activeSession(): Session = sessionLock.withLock {
        currentSession ?: (webViewSession() ?: signUpGuest().also { saveToWebView(it) }).also { currentSession = it }
    }

    // Refresh tokens are single-use: renewed tokens go back to the WebView so the site and the source keep one session
    private suspend fun renewSession(failed: Session, oldApiExpired: Boolean) = sessionLock.withLock {
        if (currentSession != failed) return@withLock
        val renewed = (if (oldApiExpired) null else refreshSession(failed))
            // The site's own page in the WebView may have renewed it, or logged in, since
            ?: webViewSession()?.takeIf { it.refreshToken != failed.refreshToken }
            ?: signUpGuest()
        saveToWebView(renewed)
        currentSession = renewed
    }

    private suspend fun refreshSession(session: Session): Session? {
        val url = apiUrl.newBuilder().addPathSegments("v4.0/user/refresh-tokens").build()
        val response = client.post(url, Fetch.XHR, RefreshRequestDto(session.refreshToken).toJsonRequestBody(), ensureSuccess = false)
        if (response.code != 200) {
            response.close()
            return null
        }
        val tokens = response.parseAs<DataDto<RefreshedTokensDto>>().data
        return session.copy(accessToken = tokens.accessToken, refreshToken = tokens.refreshToken)
    }

    private suspend fun signUpGuest(): Session {
        val deviceId = preferences.getString(PREF_DEVICE_ID, null)
            ?: UUID.randomUUID().toString().also { preferences.edit().putString(PREF_DEVICE_ID, it).apply() }
        val url = apiUrl.newBuilder().addPathSegments("v4.0/user/sign-up-guest-user").build()
        val tokens = client.post(url, Fetch.XHR, GuestRequestDto(deviceId).toJsonRequestBody()).parseAs<DataDto<GuestDataDto>>().data.tokens
        return Session(tokens.accessToken, tokens.oldApiAccessToken, tokens.refreshToken)
    }

    private suspend fun webViewSession(): Session? {
        webViewReadAt = TimeSource.Monotonic.markNow()
        val (access, oldApi, refresh) = localStorage("$STORAGE_KEYS.map(k => localStorage.getItem(k))")
            ?.parseAs<List<String?>>() ?: return null
        return if (access != null && oldApi != null && refresh != null) Session(access, oldApi, refresh) else null
    }

    private suspend fun saveToWebView(session: Session) {
        val values = listOf(session.accessToken, session.oldApiToken, session.refreshToken).toJsonString()
        localStorage("$STORAGE_KEYS.forEach((k, i) => localStorage.setItem(k, $values[i]))")
    }

    // Runs [script] on a blank page of the site's origin, as core's getLocalStorage; null without a usable WebView
    private suspend fun localStorage(script: String): String? = try {
        runWebView(timeout = 10.seconds) {
            onPageFinished { evaluateJs(script) { resolve(it) } }
            loadData(baseUrl, """<link rel="icon" href="data:,">""")
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Throwable) {
        null
    }

    private data class Session(
        val accessToken: String,
        val oldApiToken: String,
        val refreshToken: String,
    ) {
        // The access token is a JWT; the old api token has no expiry
        val expired get() = accessToken.split('.').getOrNull(1)
            ?.let { Base64.decode(it, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP).decodeToString() }
            ?.parseAs<JwtPayloadDto>()?.exp
            ?.let { Clock.System.now().epochSeconds >= it } == true
    }

    private val SManga.comicId get() = getMangaUrl(this).toHttpUrl().pathSegments.last().toInt()

    companion object {
        private const val PAGE_SIZE = 30
        private const val CHAPTER_PAGE_SIZE = 100
        private const val IMAGE_PAGE_SIZE = 200

        private const val PREF_SHOW_LOCKED = "show_locked"
        private const val PREF_DEVICE_ID = "device_id"

        private val STORAGE_KEYS = listOf("access_token", "old_access_token", "refresh_token").toJsonString()
    }
}
