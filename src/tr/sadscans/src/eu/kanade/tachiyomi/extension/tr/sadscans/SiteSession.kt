package eu.kanade.tachiyomi.extension.tr.sadscans

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Point
import android.webkit.WebView
import keiyoushi.lib.webviewpatch.WebViewPatchSet
import keiyoushi.utils.NativeWebViewApi
import keiyoushi.utils.WebMessageReplyProxy
import keiyoushi.utils.WebViewScope
import keiyoushi.utils.parseAs
import keiyoushi.utils.runWebView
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
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/** A page of the site kept open, which answers with the site's own data. Closes after a while without use. */
internal class SiteSession(
    scope: CoroutineScope,
    private val origin: String,
    private val userAgent: String,
    private val webViewPatches: WebViewPatchSet,
    path: String,
) {

    private val site = CompletableDeferred<WebMessageReplyProxy>()

    private val refusals = Channel<String>(Channel.CONFLATED)

    private val view = CompletableDeferred<WebViewScope<Unit>>()

    private val viewSize = CompletableDeferred<Point>()

    private val pageMutex = Mutex()

    private val answers = ConcurrentHashMap<Int, CompletableDeferred<Answer>>()

    private val lastId = AtomicInteger()

    @Volatile
    private var lastUsed = TimeSource.Monotonic.markNow()

    private val run = scope.async {
        webViewPatches.await()
        runWebView(SESSION_TIMEOUT) { open(origin + path) }
    }

    val isClosed get() = run.isCompleted

    fun close() = run.cancel()

    @OptIn(NativeWebViewApi::class)
    private suspend fun WebViewScope<Unit>.open(url: String) {
        userAgent = this@SiteSession.userAgent
        webMessageBridge(BRIDGE, setOf(origin)) { message, proxy ->
            val answer = message.parseAs<Answer>()
            when {
                answer.id != OPENING_ID -> answers[answer.id]?.complete(answer)
                answer.error == null -> site.complete(proxy)
                else -> refusals.trySend(answer.error)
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
            if (answers.isEmpty() && lastUsed.elapsedNow() > IDLE_TIMEOUT) resolve(Unit)
        }
        withMidiPrompt(origin) {
            loadUrl(url)
            awaitData()
        }
    }

    // The site refuses some requests at random, and the page stays blank without them
    private suspend fun WebViewScope<Unit>.awaitData() {
        var refusal: String? = null
        repeat(OPEN_ATTEMPTS) { attempt ->
            if (attempt > 0) {
                delay(RELOAD_DELAY * attempt)
                evaluateJs("location.reload()")
            }
            refusal = withTimeoutOrNull(OPEN_TIMEOUT) {
                select {
                    site.onJoin { null }
                    refusals.onReceive { it }
                }
            }
            if (site.isCompleted) return
        }
        throw IOException(refusal ?: "The site did not load")
    }

    /** The result of the site's query [name], which the page at [path] uses. */
    suspend fun query(path: String, name: String, input: JsonObjectBuilder.() -> Unit): JsonElement = ask {
        put("path", path)
        put("name", name)
        put("input", buildJsonObject(input))
    }

    suspend fun ask(request: JsonObjectBuilder.() -> Unit): JsonElement {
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
            return answer.awaitOpen().get()
        } finally {
            lastUsed = TimeSource.Monotonic.markNow()
            answers.remove(id)
        }
    }

    /** Page [number] of the chapter, as the site shows it. */
    suspend fun page(number: Int): ByteArray = pageMutex.withLock {
        val size = showPage(number, 0, 0, Color.WHITE)
        val viewSize = viewSize.awaitOpen()
        val page = Bitmap.createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888)
        // A page can be larger than the view
        val tile = Bitmap.createBitmap(viewSize.x, viewSize.y, Bitmap.Config.ARGB_8888)
        for (top in 0 until size.height step viewSize.y - STRIP_HEIGHT) {
            for (left in 0 until size.width step viewSize.x) {
                val color = Color.BLACK or Random.nextInt(0xFFFFFF)
                showPage(number, left, top, color)
                withTimeoutOrNull(DRAW_TIMEOUT) {
                    do draw(tile) while (tile.getPixel(0, tile.height - STRIP_HEIGHT / 2) != color)
                } ?: throw IOException("The page could not be copied")
                Canvas(page).drawBitmap(tile, left.toFloat(), top.toFloat(), null)
            }
        }
        val image = ByteArrayOutputStream()
        page.compress(Bitmap.CompressFormat.JPEG, 92, image)
        image.toByteArray()
    }

    private suspend fun showPage(number: Int, left: Int, top: Int, color: Int): PageSize = ask {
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
        lastUsed = TimeSource.Monotonic.markNow()
        val result = withTimeoutOrNull(ANSWER_TIMEOUT) {
            select {
                onAwait { it }
                run.onJoin { null }
            }
        }
        if (result != null) return result
        if (run.isCompleted) {
            throw runCatching { run.await() }.exceptionOrNull()?.takeUnless { it is CancellationException }
                ?: IOException("The site's page was closed, try again")
        }
        throw IOException("The site did not answer")
    }

    @Serializable
    private class PageSize(val width: Int, val height: Int)

    @Serializable
    private class Answer(val id: Int, private val result: JsonElement?, val error: String?) {
        fun get(): JsonElement = result ?: throw IOException(error)
    }

    companion object {
        private const val BRIDGE = "sadscans"

        // The script's own message, once the page has loaded
        private const val OPENING_ID = 0

        private val SCRIPT by lazy { SiteSession::class.java.getResource("/assets/site.js")!!.readText() }

        private val SESSION_TIMEOUT = 2.hours

        private val IDLE_TIMEOUT = 5.minutes

        private const val OPEN_ATTEMPTS = 3

        private val OPEN_TIMEOUT = 30.seconds

        private val RELOAD_DELAY = 5.seconds

        private val ANSWER_TIMEOUT = 2.minutes

        private val DRAW_TIMEOUT = 10.seconds

        private const val STRIP_HEIGHT = 8
    }
}
