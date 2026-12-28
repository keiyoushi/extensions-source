package eu.kanade.tachiyomi.extension.pt.sakuramangas

import eu.kanade.tachiyomi.network.HttpException
import keiyoushi.lib.webviewpatch.WebViewPatchSet
import keiyoushi.utils.TURNSTILE_AREA
import keiyoushi.utils.WebViewScope
import keiyoushi.utils.WebViewTimeoutException
import keiyoushi.utils.parseAs
import keiyoushi.utils.runWebView
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.io.IOException
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** Opens the site's pages in a WebView. */
internal class SitePages(
    val origin: String,
    private val webViewPatches: WebViewPatchSet,
    private val userAgent: () -> String,
) {

    private val host = origin.toHttpUrl().host

    private val readMutex = Mutex()

    private val loadMutex = Mutex()

    /** When the last page load started; loads start at most every [LOAD_GAP]. */
    private var lastLoad: TimeMark? = null

    /**
     * Loads [url] and polls `(script)(args, state)` from `assets/[scriptName]` until it returns the page; `state` keeps
     * the script's progress between polls. Pages are read one at a time.
     */
    suspend fun read(url: String, scriptName: String, args: String): Document = readMutex.withLock {
        val stateName = List(16) { ('a'..'z').random() }.joinToString("")
        val call = "(${asset("run.js")})(${asset(scriptName)}, $args, \"$stateName\")"
        val html = try {
            open<String>(url, READ_TIMEOUT) { isOpen ->
                blockImages = true
                poll(POLL_INTERVAL) {
                    if (!isOpen()) return@poll
                    evaluateJs(call) { output ->
                        val page = output.parseAs<String?>()?.parseAs<PageResult?>() ?: return@evaluateJs
                        page.status?.let { reject(HttpException(it)) }
                        page.html?.let { resolve(it) }
                    }
                }
            }
        } catch (e: WebViewTimeoutException) {
            throw IOException("The site's page did not load", e)
        }
        Jsoup.parse(html, url)
    }

    /** Loads [url] in a WebView that [block] has set up; `isOpen` tells whether the site's own page is there yet. */
    suspend fun <T> open(url: String, timeout: Duration, block: WebViewScope<T>.(isOpen: () -> Boolean) -> Unit): T {
        loadMutex.withLock {
            lastLoad?.let { delay(LOAD_GAP - it.elapsedNow()) }
            lastLoad = TimeSource.Monotonic.markNow()
        }
        // Set once the page asks for the site's files
        val opened = AtomicBoolean(false)
        var startedAt: TimeMark? = null
        var shown = false
        return runWebView(timeout) {
            webViewPatches.await()
            userAgent = this@SitePages.userAgent()
            interceptRequest { request ->
                if (request.url.host == host && request.url.path.orEmpty().startsWith("/dist/")) opened.store(true)
                null
            }
            onPageStarted {
                startedAt = TimeSource.Monotonic.markNow()
                // The home page, where the site sends an address it doesn't have
                if (it == "$origin/") reject(HttpException(404))
            }
            onReceivedError { request, error ->
                if (request.isForMainFrame) reject(IOException(error.description.toString()))
            }
            poll(POLL_INTERVAL) {
                if (opened.load()) {
                    if (shown) hideFromUser()
                    shown = false
                    return@poll
                }
                val waited = startedAt?.elapsedNow() ?: return@poll
                if (waited < SHOW_AFTER) return@poll
                shown = showToUser(TURNSTILE_AREA)
                if (!shown && waited > CHECK_WAIT) reject(IOException(SOLVE_MANUALLY))
            }
            block { opened.load() }
            loadUrl(url)
        }
    }

    @Serializable
    private class PageResult(val status: Int?, val html: String?)

    companion object {
        private val POLL_INTERVAL = 250.milliseconds

        private val READ_TIMEOUT = 2.minutes

        private val LOAD_GAP = 2.seconds

        private val SHOW_AFTER = 5.seconds

        private val CHECK_WAIT = 30.seconds

        private const val SOLVE_MANUALLY = "Abra o site na WebView para passar pela verificação"
    }
}

internal fun asset(name: String) = SitePages::class.java.getResource("/assets/$name")!!.readText()
