package eu.kanade.tachiyomi.extension.en.templescan

import android.util.Base64
import android.webkit.WebResourceResponse
import keiyoushi.utils.WebViewTimeoutException
import keiyoushi.utils.parseAs
import keiyoushi.utils.runWebView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import java.io.ByteArrayInputStream
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** Loads the site's pages in a WebView, one at a time, and reads what they render with an asset script. */
internal class SitePages(
    baseUrl: String,
    private val client: OkHttpClient,
    private val userAgent: () -> String,
    private val passSiteCheck: suspend (siteKey: String) -> Unit,
) {

    private val host = baseUrl.toHttpUrl().host

    private val mutex = Mutex()

    /** When the site's Turnstile check last failed, and why; rethrown until [CHECK_BACKOFF] runs out. */
    private var checkFailure: Pair<TimeMark, Exception>? = null

    /** When the last page load started; loads start at most every [LOAD_GAP], like a reader's. */
    private var lastLoad: TimeMark? = null

    /**
     * Loads [url] and polls `(script)(args, state)` from `assets/[scriptName]` until it returns a result; `state`
     * keeps the script's progress between polls. A page sent to the site's Turnstile check is loaded again once the
     * check has passed. With [awaitReport], the result waits for the reader's report, up to [REPORT_WAIT].
     */
    suspend fun read(url: String, scriptName: String, args: String = "{}", awaitReport: Boolean = false): String = mutex.withLock {
        val stateName = List(16) { ('a'..'z').random() }.joinToString("")
        val call = "(${asset("run.js")})(${asset(scriptName)}, $args, \"$stateName\")"
        try {
            load(url, call, awaitReport)
        } catch (check: SiteCheckException) {
            checkFailure?.takeIf { it.first.elapsedNow() < CHECK_BACKOFF }?.let { throw it.second }
            try {
                passSiteCheck(check.siteKey)
                load(url, call, awaitReport)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                checkFailure = TimeSource.Monotonic.markNow() to e
                throw e
            }
        }
    }

    private suspend fun load(url: String, call: String, awaitReport: Boolean): String {
        lastLoad?.let { delay(LOAD_GAP - it.elapsedNow()) }
        lastLoad = TimeSource.Monotonic.markNow()
        val siteKey = AtomicReference<String?>()
        val reportSeen = AtomicBoolean(!awaitReport)
        var readyAt: TimeMark? = null

        return try {
            runWebView<String>(timeout = TIMEOUT) {
                userAgent = this@SitePages.userAgent()
                if (originMatchedHeaderSupported) setOriginMatchedHeader("X-Requested-With", "XMLHttpRequest", setOf("https://$host", MEDIA_ORIGIN))
                interceptRequest { request ->
                    val requestHost = request.url.host
                    when {
                        requestHost == host && request.url.path == REPORT_PATH -> blocked().also { reportSeen.set(true) }
                        requestHost == host && request.url.path == VERIFY_PATH -> {
                            reject(siteKey.get()?.let(::SiteCheckException) ?: IOException("Cloudflare Turnstile did not load, check your DNS or ad blocker"))
                            blocked()
                        }
                        requestHost == host -> proxyRequest(request, client) { removeHeader("X-Requested-With") } ?: blocked()
                        requestHost == null -> null
                        request.isForMainFrame -> {
                            reject(IOException("The site moved to $requestHost, update the extension"))
                            blocked()
                        }
                        requestHost == TURNSTILE_HOST || requestHost.endsWith(".$TURNSTILE_HOST") -> {
                            TURNSTILE_KEY.find(request.url.path.orEmpty())?.let { siteKey.set(it.value) }
                            null
                        }
                        // Page images: the reader loads a few at a time and mounts the next ones once those have loaded
                        request.requestHeaders["Accept"]?.startsWith("image/") == true -> pixel()
                        else -> blocked()
                    }
                }
                onReceivedError { request, error ->
                    if (request.isForMainFrame) reject(IOException(error.description.toString()))
                }
                poll(POLL_INTERVAL) {
                    evaluateJs(call) { output ->
                        // Null while the page navigates
                        val json = output.parseAs<String?>() ?: return@evaluateJs
                        val page = json.parseAs<PageStatus?>() ?: return@evaluateJs
                        when {
                            page.check -> siteKey.get()?.let { reject(SiteCheckException(it)) }
                            page.status != null -> reject(IOException("HTTP error ${page.status}"))
                            page.error != null -> reject(IOException(page.error))
                            else -> {
                                val ready = readyAt ?: TimeSource.Monotonic.markNow().also { readyAt = it }
                                if (reportSeen.get() || ready.elapsedNow() > REPORT_WAIT) resolve(json)
                            }
                        }
                    }
                }
                loadUrl(url)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            throw e
        } catch (e: WebViewTimeoutException) {
            throw IOException("The site's page did not load", e)
        } catch (e: Throwable) {
            throw IOException(e.message, e)
        }
    }

    private class SiteCheckException(val siteKey: String) : IOException("The site's check did not pass, try again later")

    private fun asset(name: String) = javaClass.getResource("/assets/$name")!!.readText()

    // An empty 200: a failed script load fires the site's onerror handlers
    private fun blocked() = WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))

    private fun pixel() = WebResourceResponse("image/gif", null, ByteArrayInputStream(PIXEL))

    companion object {
        private const val TURNSTILE_HOST = "challenges.cloudflare.com"

        private const val MEDIA_ORIGIN = "https://media.templetoons.com"

        const val VERIFY_PATH = "/api/turnstile/verify"

        private const val REPORT_PATH = "/api/reader/report"

        /** A 1x1 transparent GIF, served for the site's images instead of downloading them. */
        private val PIXEL = Base64.decode("R0lGODlhAQABAIAAAAAAAP///yH5BAEAAAAALAAAAAABAAEAAAIBRAA7", Base64.DEFAULT)

        private val POLL_INTERVAL = 250.milliseconds

        private val TIMEOUT = 2.minutes

        private val LOAD_GAP = 2.seconds

        private val REPORT_WAIT = 3.seconds

        private val CHECK_BACKOFF = 30.seconds

        private val TURNSTILE_KEY = Regex("""0x4[A-Za-z0-9_-]{20,}""")
    }
}
