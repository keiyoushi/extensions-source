package eu.kanade.tachiyomi.extension.tr.sadscans

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Point
import android.util.Base64
import android.webkit.CookieManager
import android.webkit.WebView
import keiyoushi.lib.webviewpatch.WebViewPatchSet
import keiyoushi.utils.NativeWebViewApi
import keiyoushi.utils.WebMessageReplyProxy
import keiyoushi.utils.WebViewScope
import keiyoushi.utils.int
import keiyoushi.utils.parseAs
import keiyoushi.utils.runWebView
import keiyoushi.utils.string
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.Call
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * A page of the site kept open, which answers with the site's own data and moves from one address to another by the
 * site's own router. Closes after a while without an answer.
 */
internal class SiteSession(
    scope: CoroutineScope,
    private val origin: String,
    private val userAgent: String,
    private val webViewPatches: WebViewPatchSet,
    path: String,
) {

    private val site = CompletableDeferred<WebMessageReplyProxy>()

    private val openingErrors = Channel<Answer>(Channel.CONFLATED)

    private val view = CompletableDeferred<WebViewScope<Unit>>()

    private val viewSize = CompletableDeferred<Point>()

    private val mutex = Mutex()

    private var lastRequest = TimeSource.Monotonic.markNow()

    private var lastPage = TimeSource.Monotonic.markNow()

    private val answers = ConcurrentHashMap<Int, CompletableDeferred<Answer>>()

    private val lastId = AtomicInteger()

    @Volatile
    private var lastAnswer = TimeSource.Monotonic.markNow()

    private val run = scope.async {
        // One page of the site at a time, even while the last one closes
        openPage.withLock {
            checkRefusal()
            webViewPatches.await()
            runWebView(SESSION_TIMEOUT) { open(origin + path) }
        }
    }

    val isClosed get() = !run.isActive

    @OptIn(NativeWebViewApi::class)
    private suspend fun WebViewScope<Unit>.open(url: String) {
        userAgent = this@SiteSession.userAgent
        webMessageBridge(BRIDGE, setOf(origin)) { message, proxy ->
            val answer = message.parseAs<Answer>()
            when {
                answer.id != OPENING_ID -> answers[answer.id]?.complete(answer)
                answer.error == null -> site.complete(proxy)
                else -> openingErrors.trySend(answer)
            }
        }
        injectAtDocumentStart(SCRIPT, setOf(origin))
        // A WebView that no window shows doesn't get the focus by itself
        withNativeWebView {
            it.requestFocus()
            it.onWindowFocusChanged(true)
            viewSize.complete(Point(it.width, it.height))
        }
        view.complete(this)
        poll {
            if (answers.isEmpty() && lastAnswer.elapsedNow() > IDLE_TIMEOUT) resolve(Unit)
        }
        withMidiPrompt(origin) {
            val oldCookies = clearanceCookies()
            loadUrl(url)
            withTimeoutOrNull(OPEN_TIMEOUT) {
                var error = awaitError()
                // Cloudflare may refuse a first visit, then give its cookie: tried once more then, as the app does
                if (error?.status == 403 && awaitClearance(oldCookies)) {
                    evaluateJs("location.reload()")
                    error = awaitError()
                }
                error?.get()
            }
        }
        if (!site.isCompleted) throw refusal("The site did not load, check it in WebView or try again in a minute")
    }

    /** The error the page opened with, or null once it has the site's data. */
    private suspend fun awaitError(): Answer? = select {
        site.onJoin { null }
        openingErrors.onReceive { it }
    }

    /** Whether Cloudflare gives a cookie other than the [old] ones, from the check on the page it refused. */
    private suspend fun awaitClearance(old: List<String>): Boolean = withTimeoutOrNull(CLEARANCE_TIMEOUT) {
        while (clearanceCookies().all(old::contains)) delay(CLEARANCE_INTERVAL)
    } != null

    private fun clearanceCookies() = CookieManager.getInstance().getCookie(origin).orEmpty().split("; ")
        .filter { it.startsWith("cf_clearance=") }

    /** The result of the site's query [name], which the page at [path] uses. */
    suspend fun query(path: String, name: String, input: JsonObjectBuilder.() -> Unit): JsonElement = inTurn(QUERY_INTERVAL) {
        ask {
            put("path", path)
            put("name", name)
            put("input", buildJsonObject(input))
        }
    }

    /** The image of the site that [call] asks for. */
    suspend fun image(call: Call): ByteArray = inTurn(IMAGE_INTERVAL) {
        // Nothing waits any more for the covers of a list that was left
        if (call.isCanceled()) throw IOException("Canceled")
        Base64.decode(ask { put("image", call.request().url.encodedPath) }.string, Base64.DEFAULT)
    }

    /** The number of pages of the chapter at [path], once the app has loaded those it wants of the open one. */
    suspend fun pageCount(path: String): Int {
        while (true) {
            // The app asks for the next chapter while it still loads the last pages of this one
            inTurn { if (lastPage.elapsedNow() > PAGE_GAP) ask { put("path", path) }.int else null }?.let { return it }
            delay(PAGE_GAP)
        }
    }

    // One request at a time, at least [interval] after the one before, and none for a while after a refusal
    private suspend fun <T> inTurn(interval: Duration = Duration.ZERO, request: suspend () -> T): T = mutex.withLock {
        checkRefusal()
        delay(interval - lastRequest.elapsedNow())
        request()
    }

    private suspend fun ask(request: JsonObjectBuilder.() -> Unit): JsonElement {
        val site = site.awaitOpen()
        val id = lastId.incrementAndGet()
        val answer = CompletableDeferred<Answer>()
        answers[id] = answer
        try {
            site.postMessage(
                buildJsonObject {
                    put("id", id)
                    request()
                }.toString(),
            )
            val result = withTimeoutOrNull(ANSWER_TIMEOUT) { answer.awaitOpen() }
            if (result == null) {
                // A page that no longer answers is of no use
                run.cancel()
                throw refusal("The site did not answer, try again in a minute")
            }
            return result.get().also { lastAnswer = TimeSource.Monotonic.markNow() }
        } finally {
            lastRequest = TimeSource.Monotonic.markNow()
            answers.remove(id)
        }
    }

    /** Page [number] of the chapter at [path], as the site shows it. */
    suspend fun page(path: String, number: Int): ByteArray = inTurn {
        val size = showPage(path, number, 0, 0, Color.WHITE)
        val viewSize = viewSize.awaitOpen()
        // The longest pages take half the memory
        val config = if (size.width * size.height > LARGE_PAGE) Bitmap.Config.RGB_565 else Bitmap.Config.ARGB_8888
        val page = Bitmap.createBitmap(size.width, size.height, config)
        try {
            // A page can be larger than the view
            val tile = Bitmap.createBitmap(viewSize.x, viewSize.y, Bitmap.Config.ARGB_8888)
            for (top in 0 until size.height step viewSize.y - STRIP_HEIGHT) {
                for (left in 0 until size.width step viewSize.x) {
                    val color = Color.BLACK or Random.nextInt(0xFFFFFF)
                    showPage(path, number, left, top, color)
                    withTimeoutOrNull(DRAW_TIMEOUT) {
                        do draw(tile) while (tile.getPixel(0, tile.height - STRIP_HEIGHT / 2) != color)
                    } ?: throw IOException("The page could not be copied")
                    Canvas(page).drawBitmap(tile, left.toFloat(), top.toFloat(), null)
                }
            }
            val image = ByteArrayOutputStream()
            page.compress(Bitmap.CompressFormat.JPEG, 92, image)
            image.toByteArray()
        } finally {
            lastPage = TimeSource.Monotonic.markNow()
            page.recycle()
        }
    }

    private suspend fun showPage(path: String, number: Int, left: Int, top: Int, color: Int): PageSize = ask {
        put("path", path)
        put("page", number)
        put("left", left)
        put("top", top)
        put("color", "#" + (color and 0xFFFFFF).toString(16).padStart(6, '0'))
        put("stripHeight", STRIP_HEIGHT)
    }.parseAs()

    /** Draws what the WebView shows on [tile]. */
    @OptIn(NativeWebViewApi::class)
    private suspend fun draw(tile: Bitmap) {
        val drawn = CompletableDeferred<Unit>()
        view.awaitOpen().withNativeWebView { webView ->
            webView.postVisualStateCallback(
                0,
                object : WebView.VisualStateCallback() {
                    override fun onComplete(requestId: Long) {
                        val canvas = Canvas(tile)
                        canvas.translate(-webView.scrollX.toFloat(), -webView.scrollY.toFloat())
                        webView.draw(canvas)
                        drawn.complete(Unit)
                    }
                },
            )
        }
        drawn.awaitOpen()
    }

    private suspend fun <T : Any> Deferred<T>.awaitOpen(): T {
        val result = select {
            onAwait { it }
            run.onJoin { null }
        }
        return result ?: throw runCatching { run.await() }.exceptionOrNull()?.takeUnless { it is CancellationException }
            ?: IOException("The site's page was closed, try again")
    }

    @Serializable
    private class PageSize(val width: Int, val height: Int)

    @Serializable
    private class Answer(
        val id: Int,
        private val result: JsonElement?,
        val error: String?,
        val status: Int?,
        private val isRefused: Boolean?,
    ) {
        fun get(): JsonElement = result ?: throw when (isRefused) {
            true -> refusal("The site refuses this connection for now ($error), try again in a minute")
            else -> IOException(error)
        }
    }

    private class RefusedException(message: String) : IOException(message) {
        private val time = TimeSource.Monotonic.markNow()

        val isRecent get() = time.elapsedNow() < REFUSAL_PAUSE
    }

    companion object {
        private val openPage = Mutex()

        @Volatile
        private var lastRefusal: RefusedException? = null

        private fun refusal(message: String) = RefusedException(message).also { lastRefusal = it }

        private fun checkRefusal() {
            lastRefusal?.let { if (it.isRecent) throw it }
        }

        private const val BRIDGE = "sadscans"

        // The script's own message, once the page has loaded
        private const val OPENING_ID = 0

        private val SCRIPT by lazy { SiteSession::class.java.getResource("/assets/site.js")!!.readText() }

        private val SESSION_TIMEOUT = 2.hours

        private val IDLE_TIMEOUT = 5.minutes

        private val OPEN_TIMEOUT = 1.minutes

        private val ANSWER_TIMEOUT = 1.minutes

        private val REFUSAL_PAUSE = 1.minutes

        private val CLEARANCE_TIMEOUT = 10.seconds

        private val CLEARANCE_INTERVAL = 500.milliseconds

        private val QUERY_INTERVAL = 1.seconds

        private val IMAGE_INTERVAL = 300.milliseconds

        // More than the time between two pages the app loads one after the other
        private val PAGE_GAP = 2.seconds

        private val DRAW_TIMEOUT = 10.seconds

        private const val STRIP_HEIGHT = 8

        // In pixels, about 30 MB at four bytes each
        private const val LARGE_PAGE = 8_000_000
    }
}
