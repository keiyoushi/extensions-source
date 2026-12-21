package eu.kanade.tachiyomi.extension.all.lunaranime

import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import keiyoushi.utils.TURNSTILE_AREA
import keiyoushi.utils.WebViewScope
import keiyoushi.utils.runWebView
import keiyoushi.utils.toJsonString
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import java.io.ByteArrayInputStream
import java.io.IOException
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

// One reader tab, kept between chapters
class ReaderTab(
    private val client: OkHttpClient,
    private val baseUrl: String,
    private val userAgent: String,
    private val apiHost: String,
    private val apiPaths: List<String>,
) {
    class Answer(val url: HttpUrl, val code: Int, val body: String)

    private val ready = CompletableDeferred<WebViewScope<Unit>>()

    @Volatile
    private var visit: Visit? = null

    @Volatile
    private var lastUsed = TimeSource.Monotonic.markNow()

    @Volatile
    private var failure: Throwable? = null

    @Volatile
    var closed = false
        private set

    init {
        CoroutineScope(Dispatchers.Default).launch {
            try {
                runWebView<Unit>(TAB_TIMEOUT) {
                    userAgent = this@ReaderTab.userAgent
                    onPageFinished { ready.complete(this) }
                    interceptRequest { request -> visit?.let { answer(request, it) } }
                    poll(IDLE_TIMEOUT / 4) {
                        if (lastUsed.elapsedNow() > IDLE_TIMEOUT) resolve(Unit)
                    }
                    loadData(baseUrl, "<script>indexedDB.deleteDatabase('lunar-serenity')</script>")
                }
            } catch (e: Throwable) {
                failure = e
                ready.completeExceptionally(e)
            } finally {
                closed = true
            }
        }
    }

    private fun WebViewScope<Unit>.answer(request: WebResourceRequest, visit: Visit): WebResourceResponse? {
        val url = request.url.toString().toHttpUrlOrNull() ?: return null
        visit.watch(url)
        val isCopied = request.isForMainFrame || (url.host == apiHost && apiPaths.any(url.encodedPath::startsWith))
        if (!isCopied) return null

        // WebView adds its own to the page's requests, but only after handing them over
        val response = proxyRequest(request, client) { header("X-Requested-With", "com.android.chrome") } ?: return null
        val body = response.data?.readBytes() ?: return response
        visit.answers.trySend(Answer(url, response.statusCode, body.decodeToString()))
        return response.apply { data = ByteArrayInputStream(body) }
    }

    suspend fun <T> visit(url: String, block: suspend Visit.() -> T): T {
        val scope = ready.await()
        val visit = Visit(scope)
        this.visit = visit
        scope.evaluateJs("location.assign(${url.toJsonString()})")
        try {
            return visit.block()
        } finally {
            this.visit = null
            visit.hide()
            scope.evaluateJs("location.replace('about:blank')")
        }
    }

    inner class Visit(private val scope: WebViewScope<Unit>) {
        internal val answers = Channel<Answer>(Channel.UNLIMITED)

        @Volatile
        private var captcha: Pair<String?, TimeMark>? = null

        private var isShown = false

        internal fun watch(url: HttpUrl) {
            if (captcha != null) return
            val area = when {
                url.host == TURNSTILE_HOST -> TURNSTILE_AREA
                url.host.endsWith(HCAPTCHA_DOMAIN) -> null
                else -> return
            }
            captcha = area to TimeSource.Monotonic.markNow()
        }

        // The page, then its answers from [apiPaths]
        suspend fun next(): Answer {
            var deadline = TimeSource.Monotonic.markNow() + READ_TIMEOUT
            while (true) {
                answers.tryReceive().getOrNull()?.let {
                    hide()
                    return it
                }
                if (closed) throw failure as? IOException ?: IOException("The reader was closed, try again", failure)
                val (area, since) = captcha ?: (null to null)
                if (since != null && since.elapsedNow() >= CAPTCHA_GRACE) {
                    if (!isShown) deadline = TimeSource.Monotonic.markNow() + CAPTCHA_TIMEOUT
                    // Again each time, since a rotation of the screen hides it
                    isShown = withContext(Dispatchers.Main) { scope.showToUser(area) }
                    if (!isShown) throw IOException("Open the chapter in WebView to pass the site's check")
                }
                if (deadline.hasPassedNow()) throw IOException("The chapter did not load, open it in WebView")
                lastUsed = TimeSource.Monotonic.markNow()
                delay(POLL_INTERVAL)
            }
        }

        internal fun hide() {
            if (isShown) scope.hideFromUser()
            isShown = false
            captcha = null
        }
    }

    companion object {
        private const val TURNSTILE_HOST = "challenges.cloudflare.com"
        private const val HCAPTCHA_DOMAIN = "hcaptcha.com"
        private val TAB_TIMEOUT = 24.hours
        private val IDLE_TIMEOUT = 30.minutes
        private val READ_TIMEOUT = 60.seconds
        private val CAPTCHA_TIMEOUT = 3.minutes
        private val CAPTCHA_GRACE = 5.seconds
        private val POLL_INTERVAL = 250.milliseconds
    }
}
