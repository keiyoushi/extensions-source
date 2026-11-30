package eu.kanade.tachiyomi.extension.es.catharsisworld

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import keiyoushi.utils.NativeWebViewApi
import keiyoushi.utils.TURNSTILE_AREA
import keiyoushi.utils.WebViewScope
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonString
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okio.Buffer
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

internal class ChapterReader(
    private val url: String,
    private val first: Int,
    val hd: Boolean,
    private val view: SiteView,
    client: OkHttpClient,
    private val dir: File,
    private val scope: CoroutineScope,
    private val pageSelector: String,
    private val textSelector: String?,
    private val refusal: (String) -> String?,
    private val readerPass: suspend () -> Unit,
) {
    val pageCount = CompletableDeferred<Int>()

    private val pages = ConcurrentHashMap<Int, CompletableDeferred<File>>()

    /** The furthest page the app has asked for. */
    @Volatile
    private var wanted = first

    fun page(index: Int): CompletableDeferred<File> {
        wanted = maxOf(wanted, index)
        return pages.getOrPut(index) { CompletableDeferred() }
    }

    /** Whether this run has [index] or can still deliver it. */
    fun covers(index: Int) = pages[index]?.let { it.isCompleted && !it.isCancelled } == true || (index >= first && job.isActive)

    private class Decoded(val file: File, val copy: PageCopy)

    private class Fetched {
        @Volatile
        var result: Result<Decoded>? = null
    }

    private val fetched = ConcurrentHashMap<String, Fetched>()
    private val used = mutableSetOf<String>()

    // Pages come from the CDN's cache mirror; /lector/p is only hit so the view counter still ticks.
    // Consider it our donation to a site that pays nothing for the scans it serves.
    private val pageClient = client.newBuilder().addInterceptor { chain ->
        val path = chain.request().url.encodedPath
        val response = chain.proceed(chain.request())
        if (!response.isSuccessful) return@addInterceptor response
        val body = Buffer().apply { writeAll(response.peekBody(Long.MAX_VALUE).source()) }
        val page = Fetched().also { fetched[path] = it }
        scope.launch(decoding) {
            val file = File(dir, "fetched-${path.hashCode().toUInt()}.webp")
            page.result = runCatching { Decoded(file, pageImage(body, file)) }
        }
        response
    }.build()

    private val job = scope.launch(Dispatchers.IO) {
        try {
            dir.mkdirs()
            view.drive(
                url,
                "(${view.asset("reader.js")})(${pageSelector.toJsonString()}, ${textSelector.toJsonString()}, $hd)",
                timeout = READ_TIMEOUT,
                proxy = { request -> pageClient.takeIf { request.url.path.orEmpty().startsWith(PAGE_PATH) } },
            ) { snapshot -> step(snapshot.parseAs()) }
            val ended = IOException("El lector del capítulo se cerró")
            pages.values.forEach { it.completeExceptionally(ended) }
        } catch (e: Throwable) {
            pageCount.completeExceptionally(e)
            pages.values.forEach { it.completeExceptionally(e) }
        }
    }

    fun close() {
        job.cancel()
        dir.deleteRecursively()
    }

    private val done = mutableSetOf<Int>()

    private var pagesAtPass = -1
    private var gateTaps = 0
    private var since: TimeMark = TimeSource.Monotonic.markNow()
    private var waitingFor = -1
    private var retries = 0
    private var nudges = 0
    private var shown = false
    private var lastState: State? = null

    private enum class State { GATE, CHECK, TURNSTILE, EMPTY, PAGES }

    @Volatile
    private var screen: Screen? = null

    // Page order is read from the 'SIG:GUEST' watermark you stamp on every page. Thanks for numbering them.
    private fun match(reader: ReaderPage) {
        val screen = screen ?: return
        for (item in reader.pages) {
            if (item.index < first || item.index in done) continue
            val pixels = item.pixels ?: continue
            val top = maxOf(item.top, 0f)
            val bottom = minOf(item.top + item.height, reader.height)
            if (bottom - top < minOf(MIN_VISIBLE, item.height * 0.9f)) continue
            val area = Rect((item.left * reader.scale).toInt(), (top * reader.scale).toInt(), ((item.left + item.width) * reader.scale).toInt(), (bottom * reader.scale).toInt())
            val shown = screen.copy(area) ?: return
            val from = (top - item.top) / item.height
            val to = (bottom - item.top) / item.height
            val alike = fetched.entries
                .filter { (path, _) -> path !in used }
                .mapNotNull { (path, page) -> page.result?.getOrNull()?.let { path to it } }
                .filter { (_, decoded) -> decoded.copy.size.width == pixels.width && decoded.copy.size.height == pixels.height }
                .map { (path, decoded) -> Triple(path, decoded, difference(shown, decoded.file, from, to)) }
                .filter { (_, _, difference) -> difference.median < MAX_DIFFERENCE }
                .sortedBy { (_, _, difference) -> difference.mean }
            shown.recycle()
            val (path, decoded, best) = alike.firstOrNull() ?: continue
            val copies = alike.filter { (_, other, _) -> samePicture(decoded.copy.print, other.copy.print) }
            if ((alike - copies.toSet()).any { (_, _, other) -> other.mean < best.mean + MEAN_MARGIN }) continue
            copies.forEach { (path, _, _) -> used += path }
            val page = File(dir, "${item.index}.webp")
            decoded.file.renameTo(page)
            done += item.index
            pages.getOrPut(item.index) { CompletableDeferred() }.complete(page)
        }
    }

    private class Difference(val median: Int, val mean: Float)

    private fun difference(shown: Bitmap, file: File, from: Float, to: Float): Difference {
        val page = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = 4 })
        val part = Bitmap.createBitmap(page, 0, (from * page.height).toInt(), page.width, ((to - from) * page.height).toInt().coerceAtLeast(1))
        val rows = (GRID_COLUMNS * shown.height / shown.width).coerceIn(1, MAX_GRID_ROWS)
        val a = Bitmap.createScaledBitmap(shown, GRID_COLUMNS, rows, true)
        val b = Bitmap.createScaledBitmap(part, GRID_COLUMNS, rows, true)
        val differences = IntArray(GRID_COLUMNS * rows) { i -> abs(luminance(a.getPixel(i % GRID_COLUMNS, i / GRID_COLUMNS)) - luminance(b.getPixel(i % GRID_COLUMNS, i / GRID_COLUMNS))) }
        listOf(page, part, a, b).distinct().forEach(Bitmap::recycle)
        return Difference(differences.sorted()[differences.size / 2], differences.average().toFloat())
    }

    private fun samePicture(a: IntArray, b: IntArray) = a.indices.map { abs(a[it] - b[it]) }.sorted()[a.size / 2] < SAME_PICTURE

    @OptIn(NativeWebViewApi::class)
    private fun WebViewScope<Unit>.step(reader: ReaderPage): Step<Unit> {
        if (screen == null) withNativeWebView { screen = Surface.screenOf(it) }
        match(reader)

        val state = when {
            reader.gate != null -> State.GATE
            reader.check -> State.CHECK
            reader.turnstile -> State.TURNSTILE
            reader.pages.isEmpty() -> State.EMPTY
            else -> State.PAGES
        }
        if (state != lastState) {
            lastState = state
            since = TimeSource.Monotonic.markNow()
            waitingFor = -1
        }

        reader.gate?.let {
            if (++gateTaps > MAX_GATE_TAPS) throw IOException("Algo tapa el lector del sitio; ábrelo en WebView")
            return touch(reader.scale, reader.width, reader.height, it)
        }

        if (reader.check) {
            if (pagesAtPass != done.size) {
                pagesAtPass = done.size
                return Step.Act { done ->
                    scope.launch {
                        runCatching { readerPass() }
                        withNativeWebView { it.reload() }
                        later(RELOAD_WAIT_MS, done)
                    }
                }
            }
            if (!shown && since.elapsedNow() > CHECK_ALONE) shown = showToUser(CHECK_AREA)
            if (since.elapsedNow() > CHECK_WAIT + USER_WAIT) throw IOException(SOLVE_IN_WEBVIEW)
            return Step.Wait
        }

        if (reader.turnstile) {
            if (!shown && since.elapsedNow() > TURNSTILE_ALONE) shown = showToUser(TURNSTILE_AREA)
            if (since.elapsedNow() > CHECK_WAIT + USER_WAIT) throw IOException(SOLVE_IN_WEBVIEW)
            return Step.Wait
        }
        if (shown) {
            hideFromUser()
            shown = false
            withNativeWebView { webView ->
                val metrics = webView.resources.displayMetrics
                Surface.host(webView, metrics.widthPixels, metrics.heightPixels)
                screen = Surface.screenOf(webView)
            }
        }

        if (reader.textOnly) throw IOException("Este capítulo es solo texto; léelo en WebView")

        if (reader.pages.isEmpty()) {
            reader.text?.let(refusal)?.let { throw IOException(it) }
            if (since.elapsedNow() > PAGES_WAIT) throw IOException("El lector del sitio no mostró páginas")
            return Step.Wait
        }
        if (!pageCount.isCompleted) pageCount.complete(reader.pages.size)

        val target = reader.pages.firstOrNull { it.index >= first && it.index !in done } ?: return Step.Done(Unit)
        if (target.index > wanted + PREFETCH) return if (since.elapsedNow() > IDLE) Step.Done(Unit) else Step.Wait
        if (target.index != waitingFor) {
            waitingFor = target.index
            since = TimeSource.Monotonic.markNow()
            retries = 0
            nudges = 0
        }

        if (target.pixels != null && target.index !in done && since.elapsedNow() > NUDGE_AFTER * (nudges + 1) && target.top + target.height > reader.height * 1.5f) {
            val grip = reader.grip ?: return Step.Wait
            nudges++
            return Step.Act { done ->
                swipe(reader.scale, grip.x, grip.y, grip.x, grip.y - reader.height * 0.5f)
                later(SWIPE_WAIT_MS, done)
            }
        }

        // The page in view: its top in the upper part of the screen, or the screen within it
        if (target.top > reader.height * 0.3f || target.top + target.height < reader.height * 0.5f) {
            val grip = reader.grip ?: return Step.Wait
            val travel = target.top - reader.height * 0.1f
            return Step.Act { done ->
                if (travel > reader.height * FLING_SCREENS) {
                    fling(reader.scale, grip.x, grip.y, grip.y - reader.height * 0.6f)
                    later(FLING_WAIT_MS, done)
                } else {
                    val distance = travel.coerceIn(-reader.height * 0.6f, reader.height * 0.6f)
                    swipe(reader.scale, grip.x, grip.y, grip.x, grip.y - distance)
                    later(SWIPE_WAIT_MS, done)
                }
            }
        }

        target.retry?.takeIf { retries < MAX_RETRIES && since.elapsedNow() > RETRY_WAIT }?.let { retry ->
            retries++
            since = TimeSource.Monotonic.markNow()
            return touch(reader.scale, reader.width, reader.height, retry)
        }
        if (since.elapsedNow() > PAGE_WAIT) {
            val failed = fetched.values.firstNotNullOfOrNull { it.result?.exceptionOrNull() as? IOException }
            throw IOException("La página ${target.index + 1} no cargó" + (failed?.let { ": ${it.message}" } ?: ""), failed)
        }
        return Step.Wait
    }
}

private const val PREFETCH = 4

private val decoding = Dispatchers.IO.limitedParallelism(1)
private const val PAGE_PATH = "/lector/p/"

private const val MIN_VISIBLE = 300f
private const val GRID_COLUMNS = 16
private const val MAX_GRID_ROWS = 64
private const val MAX_DIFFERENCE = 12

private const val SAME_PICTURE = 3

private const val MEAN_MARGIN = 6f
private val NUDGE_AFTER = 3.seconds
private const val MAX_GATE_TAPS = 30
private const val MAX_RETRIES = 2
private const val RELOAD_WAIT_MS = 1500L

private const val CHECK_AREA = "div:has(> cap-widget)"
private val CHECK_ALONE = 3.seconds
private val CHECK_WAIT = 60.seconds
private val TURNSTILE_ALONE = 12.seconds
private val USER_WAIT = 2.minutes
private val PAGES_WAIT = 45.seconds
private val RETRY_WAIT = 5.seconds

private val PAGE_WAIT = 130.seconds
private val IDLE = 1.minutes
private val READ_TIMEOUT = 30.minutes
