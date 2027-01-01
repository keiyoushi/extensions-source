package eu.kanade.tachiyomi.extension.es.catharsisworld

import android.os.Build
import android.util.LruCache
import androidx.preference.ListPreference
import androidx.preference.PreferenceScreen
import eu.kanade.tachiyomi.multisrc.catharsis.Catharsis
import eu.kanade.tachiyomi.multisrc.catharsis.LiveRequest
import eu.kanade.tachiyomi.multisrc.catharsis.LiveTokenDto
import eu.kanade.tachiyomi.multisrc.catharsis.MangaDto
import eu.kanade.tachiyomi.multisrc.catharsis.READER_CHANGED
import eu.kanade.tachiyomi.multisrc.catharsis.ReaderPassRequest
import eu.kanade.tachiyomi.multisrc.catharsis.ReaderSigner
import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.source.ConfigurableSource
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.fetch
import keiyoushi.network.get
import keiyoushi.network.post
import keiyoushi.network.rateLimit
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.utils.asJsoup
import keiyoushi.utils.getIntOrNull
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.getTurnstileToken
import keiyoushi.utils.intOrNull
import keiyoushi.utils.longOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.stringOrNull
import keiyoushi.utils.toJsonRequestBody
import keiyoushi.utils.toJsonString
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.Cookie
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.jsoup.nodes.Document
import java.io.IOException
import kotlin.time.Clock
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

@Source
abstract class CatharsisWorld :
    Catharsis(),
    ConfigurableSource {

    private val preferences by getPreferencesLazy {
        if (contains(OLD_HD_PREF)) {
            edit()
                .putString(QUALITY_PREF, if (getBoolean(OLD_HD_PREF, false)) "hd" else "hq")
                .remove(OLD_HD_PREF)
                .apply()
        }
        if (contains(OLD_WEBVIEW_PREF)) edit().remove(OLD_WEBVIEW_PREF).apply()
    }

    override val apiUrl get() = "$baseUrl/api"

    override val apiHeaders get() = headersBuilder()
        .set("Accept", "application/json, text/plain, */*")
        .set("System", "catharsis")
        .set("X-FK-Sistema", "3")
        .build()

    override val mangaPath = "manga"

    override fun mangaKey(manga: MangaDto) = manga.id.toString()

    // The site shows a Manga badge on series without a type
    override val defaultType = "Manga"

    // The app's User-Agent, which the extension's own requests send
    @Volatile
    private var appUserAgent = ""

    override fun Headers.Builder.configureHeaders(): Headers.Builder {
        appUserAgent = get("User-Agent").orEmpty()
        return set("User-Agent", WEBVIEW_USER_AGENT)
    }

    private fun appUserAgentInterceptor(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.header("User-Agent") != WEBVIEW_USER_AGENT) return chain.proceed(request)
        return chain.proceed(request.newBuilder().header("User-Agent", appUserAgent).build())
    }

    override fun OkHttpClient.Builder.addReaderInterceptors(): OkHttpClient.Builder = addInterceptor(::appUserAgentInterceptor)
        .addInterceptor(::pageInterceptor)
        .addInterceptor(::apiSignatureInterceptor)
        // Page budget the site allows a guest reader
        .rateLimit(3, 7500.milliseconds) { it.encodedPath.startsWith("/lector/p/") }

    override fun getChapterUrl(chapter: SChapter) = chapterPageUrl(chapter.url).toString()

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val session = sessionMutex.withLock { openChapter(chapter.url) }
        return List(session.pageTokens.size) { i ->
            val url = HttpUrl.Builder()
                .scheme("http")
                .host(PAGE_HOST)
                .addPathSegments(chapter.url)
                .addQueryParameter("page", i.toString())
                .build()
            Page(i, imageUrl = url.toString())
        }
    }

    // The cw_rp cookie /lector/pase sets for a solved Turnstile; caller holds sessionMutex
    private suspend fun turnstilePass(chapterPage: HttpUrl, fetch: Fetch, renew: Boolean) {
        if (!renew && passCookie() != null) return
        val system = client.get("$apiUrl/system", apiHeaders, fetch).parseAs<TurnstileSystemDto>()
        val token = getTurnstileToken(chapterPage.toString(), system.turnstileSitekey, appUserAgent, action = "reader")
        client.post("$baseUrl/lector/pase", fetch, ReaderPassRequest(token, system.turnstileSitekey).toJsonRequestBody(), ensureSuccess = false)
            .ensureSiteSuccess()
            .close()
        passCookie() ?: throw Exception(PASS_REFUSED)
    }

    private fun passCookie(): Cookie? {
        val now = Clock.System.now().toEpochMilliseconds()
        return client.cookieJar.loadForRequest(baseUrl.toHttpUrl())
            .firstOrNull { it.name == PASS_COOKIE && it.expiresAt > now + 1.minutes.inWholeMilliseconds }
    }

    // The API rejects unsigned requests with a decoy catalog
    private fun apiSignatureInterceptor(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val path = request.url.encodedPath
        if (!path.startsWith("/api/")) return chain.proceed(request)
        val time = Clock.System.now().epochSeconds
        val normalized = path.removePrefix("/api/").trim('/').lowercase()
        return chain.proceed(
            request.newBuilder()
                .header("X-Cw-Sig", "$time.${fnv1a32("$time:$normalized:$API_SIGNATURE_SECRET")}")
                .build(),
        )
    }

    private fun fnv1a32(text: String): String = text.fold(FNV_OFFSET_BASIS) { hash, char -> (hash xor char.code) * FNV_PRIME }.toUInt().toString(36)

    // Page image: the chapter's page token, signed, with the heartbeat's live token
    private fun pageInterceptor(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.url.host != PAGE_HOST) return chain.proceed(request)
        val chapterUrl = request.url.encodedPath.removePrefix("/")
        val pageIndex = request.url.queryParameter("page")!!.toInt()
        return try {
            val session = runBlocking { chapterSession(chapterUrl) }
            session.failure?.let { throw it }
            synchronized(session) { fetchPage(chain, request, session, pageIndex) }
                ?: runBlocking { chapterSession(chapterUrl, rejected = session) }.let { reopened ->
                    synchronized(reopened) { fetchPage(chain, request, reopened, pageIndex) } ?: run {
                        val error = when {
                            reopened.passSpent -> Exception(PASS_REFUSED)
                            reopened.passExpired -> Exception(PASS_EXPIRED)
                            else -> IOException(READER_CHANGED)
                        }
                        reopened.failure = error
                        throw error
                    }
                }
        } catch (e: Exception) {
            throw e as? IOException ?: IOException(e.message, e)
        }
    }

    // The page as the site's reader draws it; null when the site wants a new reader pass.
    // Callers hold the session's lock, so each request carries the newest live token
    private fun fetchPage(chain: Interceptor.Chain, request: Request, session: ChapterSession, pageIndex: Int): Response? {
        val token = session.pageTokens[pageIndex]
        val url = baseUrl.toHttpUrl().newBuilder()
            .addPathSegments("lector/p")
            .addPathSegment(token)
            .addQueryParameter("q", preferences.getString(QUALITY_PREF, QUALITY_DEFAULT))
            .build()
        var liveRetried = false
        var waited = 0L
        while (true) {
            val liveToken = liveToken(chain, request, session) ?: return null
            val signer = session.signer
            val (proofName, proof) = session.proof("p", token)
            val pageRequest = request.newBuilder()
                .url(url)
                .fetch(session.fetch)
                .header(signer.buildName, signer.buildId)
                .header(proofName, proof)
                .header("X-Catharsis-Reader", "1")
                .header(signer.liveName, liveToken)
                .build()
            val response = chain.proceed(pageRequest)
            when (response.code) {
                401, 403, 409 -> {
                    val code = response.apiError()?.code
                    when {
                        // A stale live token is minted again once, like the site's reader
                        code == "LIVE_REQUIRED" && !liveRetried -> {
                            liveRetried = true
                            session.liveToken = null
                        }
                        response.code == 403 && code == "READER_PASS_REQUIRED" -> {
                            session.passSpent = true
                            return null
                        }
                        code == "LOGIN_REQUIRED" -> runBlocking { loginRequired() }
                        response.code == 403 -> throw response.siteError(code)
                        else -> {
                            if (response.code == 401) session.passExpired = true
                            return null
                        }
                    }
                }
                // Waits out READING_TOO_FAST like the site's reader
                429 -> {
                    val error = response.apiError()
                    if (error?.code != "READING_TOO_FAST") throw HttpException(429)
                    // Without a wait to honour, the site has spent the reader pass
                    val delay = error.retryAfterMs?.takeIf { it > 0 }?.plus(150) ?: run {
                        session.passSpent = true
                        return null
                    }
                    if (waited + delay > PACE_WAIT.inWholeMilliseconds) throw HttpException(429)
                    Thread.sleep(delay)
                    waited += delay
                }
                else -> {
                    if (!response.isSuccessful) return response
                    return response.pageImage()
                }
            }
        }
    }

    // Minted again every 20 s like the site's heartbeat; null when the site wants a new reader pass
    private fun liveToken(chain: Interceptor.Chain, request: Request, session: ChapterSession): String? = synchronized(session) {
        val now = Clock.System.now()
        session.liveToken?.takeIf { now - it.mintedAt < LIVE_REFRESH }?.let { return it.value }
        val signer = session.signer
        val url = baseUrl.toHttpUrl().newBuilder()
            .addPathSegment("lector")
            .addPathSegment(signer.livePath)
            .build()
        val (proofName, proof) = session.proof("v", session.heartbeat)
        val heartbeat = request.newBuilder()
            .url(url)
            .post(LiveRequest(session.heartbeat).toJsonRequestBody())
            .fetch(session.fetch)
            .header(signer.buildName, signer.buildId)
            .header(proofName, proof)
            .build()
        val response = chain.proceed(heartbeat)
        // 401: the pass expired; 404: the heartbeat path of an older reader build
        if (response.code == 401 || response.code == 404) {
            response.close()
            if (response.code == 401) session.passSpent = true
            return null
        }
        val liveToken = response.ensureSiteSuccess().parseAs<LiveTokenDto>().token
        session.liveToken = LiveToken(liveToken, now)
        val presence = request.newBuilder()
            .url("$apiUrl/presence/heartbeat")
            .post(session.presence.toJsonRequestBody())
            .fetch(session.fetch)
            .build()
        chain.proceed(presence).close()
        liveToken
    }

    private class ChapterLoad(val blob: String, val chapterId: Long, val seriesName: String?)

    // The site's anonymous reader id, kept for the install
    private val guestId: String
        get() = preferences.getString(GUEST_ID_PREF, null) ?: run {
            val random = (1..7).map { GUEST_ID_CHARS.random() }.joinToString("")
            "GUEST-${Clock.System.now().toEpochMilliseconds().toString(36)}-$random"
                .also { preferences.edit().putString(GUEST_ID_PREF, it).apply() }
        }

    private val syncHeaders get() = headersBuilder()
        .set("X-Catharsis-Decoy", "client")
        .build()

    private class LiveToken(val value: String, val mintedAt: Instant)

    private class ChapterSession(
        val signer: ReaderSigner,
        val pageTokens: List<String>,
        val heartbeat: String,
        val fetch: Fetch,
        val presence: PresenceRequest,
        private val clockOffset: Long,
    ) {
        @Volatile var liveToken: LiveToken? = null

        @Volatile var passSpent = false

        @Volatile var passExpired = false

        // Why the reopened session failed; the chapter's other pages fail with it without asking again
        @Volatile var failure: Exception? = null

        fun proof(scope: String, subject: String) = signer.proof(scope, subject, Clock.System.now().toEpochMilliseconds() + clockOffset)
    }

    private class FailedOpen(val chapterUrl: String, val failedAt: Instant, val error: Exception)

    private val sessionMutex = Mutex()
    private val chapterSessions = LruCache<String, ChapterSession>(10)
    private var failedOpen: FailedOpen? = null

    // Session for pageInterceptor; a failed open replays for a minute
    private suspend fun chapterSession(chapterUrl: String, rejected: ChapterSession? = null): ChapterSession = sessionMutex.withLock {
        val now = Clock.System.now()
        chapterSessions[chapterUrl]
            ?.takeIf { it !== rejected }
            ?.let { return@withLock it }
        failedOpen
            ?.takeIf { it.chapterUrl == chapterUrl && now - it.failedAt < 1.minutes }
            ?.let { throw it.error }
        try {
            openChapter(chapterUrl, renewPass = rejected?.passSpent == true)
        } catch (e: Exception) {
            failedOpen = FailedOpen(chapterUrl, now, e)
            throw e
        }
    }

    // Caller holds sessionMutex
    private suspend fun openChapter(chapterUrl: String, renewPass: Boolean = false): ChapterSession {
        val chapterPage = chapterPageUrl(chapterUrl)
        val fetch = Fetch.XHR.from(chapterPage)
        if (renewPass) turnstilePass(chapterPage, fetch, renew = true)
        // Like a page load, the chapter page carries its loader data; .data only after a new reader pass
        val page = client.get(chapterPage, Fetch.DOCUMENT, ensureSuccess = false).ensureSiteSuccess()
        val document = page.asJsoup()
        val signer = readerSigner(document, chapterPage)
        val arrival = PresenceRequest(chapterPage.encodedPath, "CATHARSIS", "mobile", guestId, null, null, null)
        client.post("$apiUrl/presence/heartbeat", fetch, arrival.toJsonRequestBody()).close()
        val load = loadChapter(document.loaderData(), page, signer)
            ?: run {
                turnstilePass(chapterPage, fetch, renew = true)
                val data = client.get(chapterPageUrl(chapterUrl, ".data"), fetch, ensureSuccess = false).ensureSiteSuccess()
                loadChapter(data.parseAs<JsonArray>(), data, signer)
            }
            ?: throw Exception("No se pudo verificar el lector; vuelve a abrir el capítulo")
        val data = try {
            signer.decryptLoader(load.blob).parseAs<ReaderDataDto>()
        } catch (e: SerializationException) {
            throw IOException(READER_CHANGED, e)
        }
        // Proofs carry the site's time: it refuses those of a device whose clock is minutes off
        val clockOffset = data.siteTime?.let { it - Clock.System.now().toEpochMilliseconds() } ?: 0
        val (mangaId, number) = chapterUrl.split("/", limit = 2)
        val presence = PresenceRequest(
            path = chapterPage.encodedPath,
            title = "CATHARSIS",
            device = "mobile",
            guestId = guestId,
            totalPages = data.pageTokens.size,
            mangaTitle = load.seriesName ?: mangaId,
            chapterNum = JsonPrimitive(number.toBigDecimal()),
        )
        val session = ChapterSession(signer, data.pageTokens, data.heartbeat, fetch, presence, clockOffset)
        client.post("$apiUrl/mangas/chapters/${load.chapterId}/sync-session", syncHeaders, fetch, SyncSessionRequest(load.chapterId, Clock.System.now().toEpochMilliseconds(), 2).toJsonRequestBody()).close()
        client.post("$apiUrl/presence/heartbeat", fetch, presence.toJsonRequestBody()).close()
        chapterSessions.put(chapterUrl, session)
        failedOpen = null
        return session
    }

    // The chapter's loader data; null while it asks for a reader pass
    private suspend fun loadChapter(stream: JsonArray, response: Response, signer: ReaderSigner): ChapterLoad? {
        val state = stream.turboStreamValue("state")?.stringOrNull
        when (state) {
            "captcha" -> return null
            "error" -> {
                val status = stream.turboStreamValue("status")?.intOrNull
                val code = stream.turboStreamValue("code")?.stringOrNull
                if (status == 401 || code == "LOGIN_REQUIRED") loginRequired()
                throw response.siteError(code, status ?: response.code)
            }
        }
        // Novel chapters carry their text instead of page images
        val contentType = stream.turboStreamValue("tipo_contenido")?.stringOrNull
        if (state == "ok" && contentType != null && contentType != "imagenes") {
            throw Exception("Este capítulo es solo texto; léelo en WebView")
        }
        val blob = stream.turboStreamValue(signer.loaderField)?.stringOrNull
        if (blob == null && state == "ok") throw IOException(READER_CHANGED)
        blob ?: throw Exception("Capítulo no disponible: $state; ábrelo en WebView")
        val chapterId = stream.turboStreamValue("id")?.longOrNull ?: throw IOException(READER_CHANGED)
        return ChapterLoad(blob, chapterId, stream.turboStreamValue("nombre")?.stringOrNull)
    }

    // Signer of the reader build the chapter page loads, kept while the page gives it the same values; caller holds sessionMutex
    private suspend fun readerSigner(document: Document, chapterPage: HttpUrl): ReaderSigner {
        val bundleUrl = document.selectFirst("link[rel=modulepreload][href*=/chapter-viewer-]")?.absUrl("href")
            ?: throw IOException(READER_CHANGED)
        val build = preferences.getString(READER_BUILD_PREF, null)?.parseAs<ReaderBuild>()
            ?.takeIf { it.fits(bundleUrl, document) }
            ?: run {
                val bundle = client.get(bundleUrl, Fetch.SCRIPT.from(chapterPage)).body.string()
                ReaderSecret.read(bundleUrl, bundle, document)
                    .also { preferences.edit().putString(READER_BUILD_PREF, it.toJsonString()).apply() }
            }
        return ReaderSigner("cw", build.secret)
    }

    // "<manga id>/<number>" as the site's chapter page
    private fun chapterPageUrl(chapterUrl: String, suffix: String = ""): HttpUrl {
        val (mangaId, number) = chapterUrl.split("/", limit = 2)
        return baseUrl.toHttpUrl().newBuilder()
            .addPathSegment("manga")
            .addPathSegment(mangaId)
            .addPathSegment("chapter")
            .addPathSegment(number + suffix)
            .build()
    }

    // The turbo-stream the page hands its loader in streamController.enqueue("...") calls
    private fun Document.loaderData(): JsonArray {
        val text = select("script").joinToString("") { script ->
            ENQUEUE_REGEX.findAll(script.data()).joinToString("") { "\"${it.groupValues[1]}\"".parseAs<String>() }
        }
        return text.lineSequence().first().parseAs<JsonArray>()
    }

    // React Router turbo-stream: a flat array whose objects map "_<index of a key>" to the index of its value;
    // negative indexes stand for null and other constants
    private fun JsonArray.turboStreamValue(key: String): JsonElement? {
        val keyIndex = indexOfFirst { it is JsonPrimitive && it.isString && it.content == key }
        if (keyIndex < 0) return null
        val valueIndex = firstNotNullOfOrNull { (it as? JsonObject)?.getIntOrNull("_$keyIndex") } ?: return null
        return getOrNull(valueIndex)
    }

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        ListPreference(screen.context).apply {
            key = QUALITY_PREF
            title = "Calidad de imagen"
            entries = arrayOf("Carga rápida", "Equilibrada", "Máxima calidad")
            entryValues = arrayOf("sd", "hq", "hd")
            setDefaultValue(QUALITY_DEFAULT)
            summary = "%s"
        }.also(screen::addPreference)
    }

    companion object {
        private val PACE_WAIT = 2.minutes
        private val LIVE_REFRESH = 20.seconds
        private const val PASS_COOKIE = "cw_rp"
        private const val API_SIGNATURE_SECRET = "cw26:xmas"
        private val FNV_OFFSET_BASIS = 0x811c9dc5.toInt()
        private const val FNV_PRIME = 0x01000193
        private const val PASS_REFUSED = "El sitio rechazó el pase de lectura; vuelve a intentarlo en unos minutos"
        private const val PASS_EXPIRED = "El pase de lectura caducó; vuelve a abrir el capítulo"
        private const val PAGE_HOST = "catharsisworld.invalid"
        private const val FIREFOX_VERSION = 146
        private val WEBVIEW_USER_AGENT = "Mozilla/5.0 (Android ${Build.VERSION.RELEASE}; Mobile; rv:$FIREFOX_VERSION.0) Gecko/$FIREFOX_VERSION.0 Firefox/$FIREFOX_VERSION.0"
        private const val QUALITY_PREF = "image_quality"
        private const val GUEST_ID_PREF = "guest_id"
        private val ENQUEUE_REGEX = Regex("""streamController\.enqueue\("((?:[^"\\]++|\\.)*+)"\)""")
        private const val GUEST_ID_CHARS = "0123456789abcdefghijklmnopqrstuvwxyz"
        private const val QUALITY_DEFAULT = "hd"
        private const val OLD_HD_PREF = "hd_quality"
        private const val OLD_WEBVIEW_PREF = "webview_browser"
        private const val READER_BUILD_PREF = "reader_build"
    }
}
