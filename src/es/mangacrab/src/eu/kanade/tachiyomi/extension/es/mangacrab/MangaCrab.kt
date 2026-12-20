package eu.kanade.tachiyomi.extension.es.mangacrab

import android.annotation.SuppressLint
import android.app.Application
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebView
import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.asJsoup
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.long
import keiyoushi.utils.parseAs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.Response
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

@Source
abstract class MangaCrab :
    KeiSource(),
    ConfigurableSource {

    private val preferences by getPreferencesLazy()

    private val apiUrl get() = "$baseUrl/api/mv"

    private val mvClientMutex = Mutex()
    private val tokenMutex = Mutex()

    @Volatile
    private var lastScanMark: TimeMark? = null

    @Volatile
    private var turnstileFailedMark: TimeMark? = null

    @Volatile
    private var tokenState: TokenState? = null

    private class TokenState(val client: String, val value: String, val issuedAt: TimeMark, val ttl: Duration)

    private data class TokenSpec(val path: String, val tokenHeader: String, val cfHeader: String)

    private fun defaultSpec() = TokenSpec(DEFAULT_TOKEN_PATH, DEFAULT_TOKEN_HEADER, DEFAULT_CF_HEADER)

    private fun storedSpec() = TokenSpec(
        preferences.getString(PREF_TOKEN_PATH, null) ?: DEFAULT_TOKEN_PATH,
        preferences.getString(PREF_TOKEN_HEADER, null) ?: DEFAULT_TOKEN_HEADER,
        preferences.getString(PREF_CF_HEADER, null) ?: DEFAULT_CF_HEADER,
    )

    private fun HttpException.isAuthError() = code == 401 || code == 403

    private suspend fun apiGet(url: HttpUrl): Response {
        val mvClient = preferences.getString(PREF_MV_CLIENT, null) ?: fetchMvClient(null)
        try {
            return getWithToken(url, mvClient, forceRenew = false)
        } catch (e: HttpException) {
            if (!e.isAuthError()) throw e
        }
        try {
            return getWithToken(url, mvClient, forceRenew = true)
        } catch (e: HttpException) {
            if (!e.isAuthError()) throw e
            val freshMvClient = fetchMvClient(mvClient)
            if (freshMvClient == mvClient) throw e
            return getWithToken(url, freshMvClient, forceRenew = false)
        }
    }

    private suspend fun getWithToken(url: HttpUrl, mvClient: String, forceRenew: Boolean): Response {
        val token = getToken(mvClient, forceRenew)
        return client.get(url, apiHeaders(mvClient, token), Fetch.XHR)
    }

    private fun apiHeaders(mvClient: String, token: String?): Headers = headersBuilder()
        .set(mvClient.substringBefore(':'), mvClient.substringAfter(':'))
        .apply { if (token != null) set(storedSpec().tokenHeader, token) }
        .build()

    private suspend fun getToken(mvClient: String, force: Boolean): String = tokenMutex.withLock {
        val cached = tokenState
        if (!force && cached != null && cached.client == mvClient && cached.issuedAt.elapsedNow() < cached.ttl / 2) {
            return cached.value
        }
        requestToken(mvClient, storedSpec()).value
    }

    private suspend fun requestToken(mvClient: String, spec: TokenSpec): TokenState {
        val turnstile = solveTurnstile()
        val headers = headersBuilder()
            .set(mvClient.substringBefore(':'), mvClient.substringAfter(':'))
            .apply { if (turnstile != null) set(spec.cfHeader, turnstile) }
            .build()
        val response = try {
            client.get("$baseUrl${spec.path}".toHttpUrl(), headers, Fetch.XHR)
        } catch (e: HttpException) {
            if (turnstile == null && e.code == 403) throw TurnstileRequiredException()
            throw e
        }
        val obj = response.parseAs<JsonElement>().jsonObject
        val token = TOKEN_KEYS.firstNotNullOfOrNull { (obj[it] as? JsonPrimitive)?.contentOrNull }
            ?: throw Exception("Respuesta de token no válida")
        val ttl = (EXPIRES_KEYS.firstNotNullOfOrNull { (obj[it] as? JsonPrimitive)?.longOrNull }?.seconds ?: DEFAULT_TOKEN_TTL)
            .coerceAtLeast(10.seconds)
        val state = TokenState(mvClient, token, TimeSource.Monotonic.markNow(), ttl)
        tokenState = state
        return state
    }

    private suspend fun canIssueToken(mvClient: String, spec: TokenSpec): Boolean = try {
        tokenMutex.withLock { requestToken(mvClient, spec) }
        true
    } catch (e: HttpException) {
        false
    } catch (e: java.io.IOException) {
        false
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun solveTurnstile(): String? {
        turnstileFailedMark?.let { if (it.elapsedNow() < TURNSTILE_RETRY_DELAY) return null }
        val siteKey = preferences.getString(PREF_SITEKEY, null) ?: DEFAULT_SITEKEY
        val app = Injekt.get<Application>()
        val userAgent = headersBuilder().build()["User-Agent"]
        val mainHandler = Handler(Looper.getMainLooper())
        val token = withContext(Dispatchers.Main) {
            withTimeoutOrNull(TURNSTILE_TIMEOUT_MS) {
                suspendCancellableCoroutine<String?> { cont ->
                    val webView = WebView(app)
                    val done = AtomicBoolean(false)
                    fun finish(result: String?) {
                        if (!done.compareAndSet(false, true)) return
                        mainHandler.post {
                            webView.stopLoading()
                            webView.destroy()
                        }
                        if (cont.isActive) cont.resume(result)
                    }
                    webView.settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        if (userAgent != null) userAgentString = userAgent
                    }
                    webView.addJavascriptInterface(TurnstileBridge { finish(it) }, "AndroidTurnstile")
                    cont.invokeOnCancellation { finish(null) }
                    webView.loadDataWithBaseURL("$baseUrl/", turnstileHtml(siteKey), "text/html", "utf-8", null)
                }
            }
        }?.takeIf { it.isNotBlank() }
        turnstileFailedMark = if (token == null) TimeSource.Monotonic.markNow() else null
        return token
    }

    private fun turnstileHtml(siteKey: String) = """
        <!DOCTYPE html><html><head><meta name="viewport" content="width=device-width"></head><body>
        <div id="w"></div>
        <script>
        function go() {
          try {
            turnstile.render('#w', {
              sitekey: '$siteKey',
              appearance: 'interaction-only',
              callback: function (t) { AndroidTurnstile.onToken(t); },
              'error-callback': function () { AndroidTurnstile.onError(); }
            });
          } catch (e) { AndroidTurnstile.onError(); }
        }
        </script>
        <script src="https://challenges.cloudflare.com/turnstile/v0/api.js?render=explicit" async defer onload="go()"></script>
        </body></html>
    """.trimIndent()

    private suspend fun fetchMvClient(stale: String?): String = mvClientMutex.withLock {
        preferences.getString(PREF_MV_CLIENT, null)?.takeIf { it != stale }?.let { return it }
        if (stale != null && lastScanMark?.let { it.elapsedNow() < RESCAN_COOLDOWN } == true) return stale
        lastScanMark = TimeSource.Monotonic.markNow()

        val home = client.get(baseUrl, Fetch.DOCUMENT).asJsoup()
        val scriptUrls = (
            home.select("link[rel=modulepreload]").map { it.absUrl("href") } +
                home.select("script[src]").map { it.absUrl("src") }
            ).filter { it.isNotBlank() }.distinct().take(MAX_SCRIPTS)

        val strict = LinkedHashSet<String>()
        val loose = LinkedHashSet<String>()
        var siteKey: String? = null
        var tokenPath: String? = null
        var tokenHeader: String? = null
        var cfHeader: String? = null
        for (scriptUrl in scriptUrls) {
            val script = try {
                client.get(scriptUrl, Fetch.SCRIPT).body.string()
            } catch (e: java.io.IOException) {
                continue
            } catch (e: HttpException) {
                continue
            }
            MV_CLIENT_REGEXES.forEachIndexed { index, regex ->
                regex.findAll(script).forEach {
                    (if (index == 0) strict else loose) += "${it.groupValues[1]}:${it.groupValues[2]}"
                }
            }
            SITEKEY_REGEX.find(script)?.let { siteKey = it.groupValues[1] }
            TOKEN_PATH_REGEX.find(script)?.let { tokenPath = it.groupValues[1] }
            TOKEN_HEADER_REGEX.find(script)?.let { tokenHeader = it.groupValues[1] }
            CF_HEADER_REGEX.find(script)?.let { cfHeader = it.groupValues[1] }
        }
        siteKey?.let { preferences.edit().putString(PREF_SITEKEY, it).apply() }

        val discovered = TokenSpec(
            tokenPath ?: DEFAULT_TOKEN_PATH,
            tokenHeader ?: DEFAULT_TOKEN_HEADER,
            cfHeader ?: DEFAULT_CF_HEADER,
        )
        val specs = listOf(discovered, defaultSpec()).distinct()
        val candidates = (strict + loose).take(MAX_CANDIDATES)

        var working: Pair<String, TokenSpec>? = null
        search@ for (spec in specs) {
            for (candidate in candidates) {
                if (canIssueToken(candidate, spec)) {
                    working = candidate to spec
                    break@search
                }
            }
        }
        val (mvClient, workingSpec) = working ?: throw Exception("No se encontró el cliente de la API")
        preferences.edit()
            .putString(PREF_MV_CLIENT, mvClient)
            .putString(PREF_TOKEN_PATH, workingSpec.path)
            .putString(PREF_TOKEN_HEADER, workingSpec.tokenHeader)
            .putString(PREF_CF_HEADER, workingSpec.cfHeader)
            .apply()
        mvClient
    }

    override suspend fun getPopularMangaList(page: Int): MangasPage = getMangas(page, feed = "discover")

    override suspend fun getLatestMangaList(page: Int): MangasPage = getMangas(page, feed = "updated")

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val genres = filters.firstInstanceOrNull<GenreFilter>()
        return getMangas(
            page = page,
            query = query,
            genres = genres?.included.orEmpty(),
            excludedGenres = genres?.excluded.orEmpty(),
            status = filters.firstInstanceOrNull<StatusFilter>()?.selected.orEmpty(),
            origin = filters.firstInstanceOrNull<OriginFilter>()?.selected.orEmpty(),
            ranking = filters.firstInstanceOrNull<RankingFilter>()?.selected.orEmpty(),
            feed = filters.firstInstanceOrNull<FeedFilter>()?.selected ?: "discover",
        )
    }

    private suspend fun getMangas(
        page: Int,
        query: String = "",
        genres: String = "",
        excludedGenres: String = "",
        status: String = "",
        origin: String = "",
        ranking: String = "",
        feed: String,
    ): MangasPage {
        val url = "$apiUrl/mangas".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())
            .addQueryParameter("per_page", PER_PAGE.toString())
            .addQueryParameter("search", query)
            .apply {
                if (genres.isNotEmpty()) addQueryParameter("genres", genres)
                if (excludedGenres.isNotEmpty()) addQueryParameter("exclude_genres", excludedGenres)
            }
            .addQueryParameter("status", status)
            .addQueryParameter("origin", origin)
            .addQueryParameter("chapter_type", "")
            .addQueryParameter("ranking", ranking)
            .addQueryParameter("feed", feed)
            .addQueryParameter("nsfw", "false")
            .addQueryParameter("nsfw_only", "false")
            .build()

        val dto = apiGet(url).parseAs<MangasDto>()
        return MangasPage(dto.items.map { it.toSManga() }, dto.pagination.hasNext)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.topPrivateDomain() != baseUrl.toHttpUrl().topPrivateDomain()) return null
        if (url.pathSegments.getOrNull(0) != "series") return null
        val slug = url.pathSegments.getOrNull(1)?.takeIf { it.isNotEmpty() } ?: return null
        return getMangaDto(slug).toSManga().apply { initialized = true }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val slug = getMangaUrl(manga).toHttpUrl().pathSegments[1]
        val savedId = manga.memo["mangaId"]?.long
        val details = if (savedId == null) getMangaDto(slug) else null
        val mangaId = savedId ?: details!!.id
        return SMangaUpdate(
            manga = {
                when {
                    details != null -> details.toSManga()
                    fetchDetails -> getMangaDto(slug).toSManga()
                    else -> manga
                }
            },
            chapters = { if (fetchChapters) getChapters(mangaId) else chapters },
        )
    }

    private suspend fun getMangaDto(slug: String): MangaDto = apiGet("$apiUrl/mangas/by-slug/$slug".toHttpUrl()).parseAs()

    private suspend fun getChapters(mangaId: Long): List<SChapter> {
        val showLocked = preferences.getBoolean(PREF_SHOW_LOCKED, false)
        val url = "$apiUrl/mangas/$mangaId/chapters".toHttpUrl().newBuilder()
            .addQueryParameter("per_page", CHAPTERS_PER_PAGE.toString())
            .build()
        return apiGet(url)
            .parseAs<ChaptersDto>()
            .items
            .filter { showLocked || !it.isLocked }
            .map { it.toSChapter(mangaId) }
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val mangaId = chapter.memo["mangaId"]?.long
            ?: throw Exception("Actualiza la lista de capítulos")

        val url = "$apiUrl/mangas/$mangaId/chapter".toHttpUrl().newBuilder()
            .addQueryParameter("chapter_slug", getChapterUrl(chapter).toHttpUrl().pathSegments.last())
            .build()
        val dto = apiGet(url).parseAs<ChapterContentDto>()

        if (dto.isLocked) {
            throw Exception(
                if (dto.scheduleTs == 0L) {
                    "Capítulo VIP bloqueado"
                } else {
                    "Capítulo VIP bloqueado hasta el ${Instant.ofEpochSecond(dto.scheduleTs).atZone(ZoneId.systemDefault()).format(UNLOCK_FORMAT)}"
                },
            )
        }

        val securityHeader = dto.security?.takeIf { it.enabled == 1 }?.header
        val content = dto.content ?: return emptyList()
        if (!content.text.isNullOrEmpty()) throw Exception("Los capítulos de novela no son compatibles")
        return (content.pages + content.images).mapIndexed { index, imageUrl ->
            Page(index, imageUrl = if (securityHeader == null) imageUrl else "$imageUrl#$securityHeader")
        }
    }

    override fun getImageRequest(page: Page): Request {
        val request = super.getImageRequest(page)
        val securityHeader = request.url.fragment ?: return request
        return request.newBuilder().header("fansy", securityHeader).build()
    }

    override val supportsFilterFetching: Boolean get() = true

    override suspend fun fetchFilterData(): JsonElement = apiGet("$apiUrl/mangas/filters".toHttpUrl()).parseAs<JsonElement>()

    override fun getFilterList(data: JsonElement?): FilterList {
        val filters = data?.parseAs<FiltersDto>() ?: return FilterList()
        return FilterList(
            FeedFilter(filters.feeds),
            RankingFilter(filters.rankings),
            StatusFilter(filters.statuses),
            OriginFilter(filters.origins),
            GenreFilter(filters.genres),
        )
    }

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        SwitchPreferenceCompat(screen.context).apply {
            key = PREF_SHOW_LOCKED
            title = "Mostrar capítulos bloqueados"
            summary = "Muestra con 🔒 los capítulos VIP de acceso anticipado."
            setDefaultValue(false)
        }.also(screen::addPreference)
    }

    private companion object {
        const val PER_PAGE = 24
        const val CHAPTERS_PER_PAGE = 5000
        const val PREF_MV_CLIENT = "pref_mv_header"
        const val PREF_SITEKEY = "pref_mv_sitekey"
        const val PREF_TOKEN_PATH = "pref_mv_token_path"
        const val PREF_TOKEN_HEADER = "pref_mv_token_header"
        const val PREF_CF_HEADER = "pref_mv_cf_header"
        const val DEFAULT_SITEKEY = "0x4AAAAAAG3zWUqUIcQtYn2x"
        const val DEFAULT_TOKEN_PATH = "/api/mv/token"
        const val DEFAULT_TOKEN_HEADER = "x-mv-token"
        const val DEFAULT_CF_HEADER = "x-mv-cf"
        const val TURNSTILE_TIMEOUT_MS = 40_000L
        val TURNSTILE_RETRY_DELAY = 3.minutes
        val DEFAULT_TOKEN_TTL = 5.minutes
        val RESCAN_COOLDOWN = 2.minutes
        val TOKEN_KEYS = listOf("token", "access_token", "accessToken")
        val EXPIRES_KEYS = listOf("expires_in", "expiresIn", "ttl")
        val SITEKEY_REGEX = Regex("""sitekey\s*:\s*[`"']?(0x[A-Za-z0-9_-]{10,})[`"']?""")
        val TOKEN_PATH_REGEX = Regex("""[`"'](/api/[A-Za-z0-9_/-]*token[A-Za-z0-9_/-]*)[`"']""")
        val TOKEN_HEADER_REGEX = Regex("""\[\s*[`"'](x-[A-Za-z0-9-]*token)[`"']\s*\]\s*=""")
        val CF_HEADER_REGEX = Regex("""[`"'](x-[A-Za-z0-9-]*cf)[`"']\s*:""")
        val MV_CLIENT_REGEXES = listOf(
            Regex("""return\s*\{\s*["'`]([A-Za-z0-9-]+)["'`]\s*:\s*[`"']([A-Za-z0-9_-]+)[`"']\s*\}\s*\}\s*function"""),
            Regex("""\{\s*["'`]([A-Za-z][A-Za-z0-9-]{1,30})["'`]\s*:\s*[`"']([A-Za-z0-9_-]{16,64})[`"']\s*\}"""),
        )
        const val MAX_SCRIPTS = 25
        const val MAX_CANDIDATES = 3
        const val PREF_SHOW_LOCKED = "pref_show_locked"
        val UNLOCK_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm", Locale.ROOT)
    }
}

private class TurnstileRequiredException : Exception("Cloudflare pide verificación: abre la fuente en WebView, resuélvela y vuelve a intentarlo")

private class TurnstileBridge(private val onResult: (String?) -> Unit) {
    @JavascriptInterface
    fun onToken(token: String?) = onResult(token)

    @JavascriptInterface
    fun onError() = onResult(null)
}
