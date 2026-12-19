package eu.kanade.tachiyomi.extension.ja.pdftoshokan

import android.webkit.WebResourceResponse
import keiyoushi.utils.TURNSTILE_AREA
import keiyoushi.utils.asJsoup
import keiyoushi.utils.parseAs
import keiyoushi.utils.runWebView
import keiyoushi.utils.toJsonString
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Document
import java.io.ByteArrayInputStream
import java.io.IOException
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

internal class BrowserDocument(private val baseUrl: String, private val templateUserAgent: String) {
    private val mutex = Mutex()
    private var warmed = false
    private var lastLoad: TimeMark? = null

    suspend fun read(url: String): Document = mutex.withLock {
        lastLoad?.let { delay(2.seconds - it.elapsedNow()) }
        lastLoad = TimeSource.Monotonic.markNow()
        val host = url.toHttpUrl().host
        val html = runWebView<String>(timeout = 90.seconds) {
            CHROME_VERSION_REGEX.find(userAgent)?.groupValues?.get(1)?.let { version ->
                userAgent = chromiumUserAgent(templateUserAgent, version)
            }
            configureRequestedWith(baseUrl)
            interceptRequest { request ->
                val resourceHost = request.url.host.orEmpty()
                if (resourceHost == host || resourceHost == "challenges.cloudflare.com" || resourceHost.endsWith(".challenges.cloudflare.com") ||
                    resourceHost == "ca1.cloudflarecaptcha.com" || resourceHost == "ca2.cloudflarecaptcha.com" || resourceHost in SCRIPT_HOSTS
                ) {
                    null
                } else {
                    // A failed script response can trigger the site's error handlers.
                    WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                }
            }
            onReceivedError { request, error ->
                if (request.isForMainFrame) reject(IOException(error.description.toString()))
            }
            var loadingTarget = warmed || url == "$baseUrl/"
            var pendingChecks = 0
            var readyAt: TimeMark? = null
            poll(1.seconds) {
                evaluateJs(DOCUMENT_STATE) { result ->
                    when (result.parseAs<String?>()) {
                        "blocked" -> reject(IOException("サイトがこの接続をブロックしています。ブラウザでアクセス状況をご確認ください"))
                        "ready" -> {
                            hideFromUser()
                            pendingChecks = 0
                            val settled = readyAt ?: TimeSource.Monotonic.markNow().also { readyAt = it }
                            // Leave time for the site's session and verification requests before navigating or teardown.
                            if (settled.elapsedNow() >= 2.seconds) {
                                warmed = true
                                if (!loadingTarget) {
                                    loadingTarget = true
                                    readyAt = null
                                    evaluateJs("location.assign(${url.toJsonString()})")
                                } else {
                                    evaluateJs("document.documentElement.outerHTML") { resolve(it.parseAs<String>()) }
                                }
                            }
                        }
                        else -> {
                            readyAt = null
                            if (++pendingChecks >= 8 && !showToUser(TURNSTILE_AREA) && pendingChecks >= 30) {
                                reject(IOException("サイトの確認が必要です。WebViewで開いてから再試行してください"))
                            }
                        }
                    }
                }
            }
            loadUrl(if (loadingTarget) url else "$baseUrl/", mapOf("Referer" to "$baseUrl/"))
        }
        html.asJsoup(url)
    }
}

private val SCRIPT_HOSTS = setOf("ajax.googleapis.com", "cdnjs.cloudflare.com", "cdn.jsdelivr.net", "unpkg.com")

private const val DOCUMENT_STATE = """(() => {
    if (location.pathname === '/ban.html' || document.querySelector('h1')?.textContent.trim() === 'Access Restricted') return 'blocked';
    if (document.readyState !== 'loading' && (document.querySelector('h1.entry-title') || [...document.scripts].some(script => script.textContent.includes('HES_CONFIG')))) return 'ready';
    return null;
})()"""
