package eu.kanade.tachiyomi.extension.ja.pdftoshokan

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
import java.io.IOException
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

internal class BrowserDocument(private val baseUrl: String, private val sourceUserAgent: String) {
    private val mutex = Mutex()
    private var warmed = false
    private var lastLoad: TimeMark? = null

    suspend fun read(url: String): Document = mutex.withLock {
        lastLoad?.let { delay(2.seconds - it.elapsedNow()) }
        lastLoad = TimeSource.Monotonic.markNow()
        val host = url.toHttpUrl().host
        val html = runWebView<String>(timeout = 90.seconds) {
            userAgent = sourceUserAgent
            configureRequestedWith(baseUrl)
            interceptRequest { request ->
                val resourceHost = request.url.host.orEmpty()
                if (BrowserSupport.isAllowedHost(resourceHost, host)) {
                    null
                } else {
                    BrowserSupport.emptyResponse()
                }
            }
            onReceivedError { request, error ->
                if (request.isForMainFrame) reject(IOException(error.description.toString()))
            }
            var loadingTarget = warmed || url == "$baseUrl/"
            var pendingChecks = 0
            var readyAt: TimeMark? = null
            poll(1.seconds) {
                evaluateJs(BrowserSupport.PAGE_STATE) { result ->
                    when (result.parseAs<String?>()) {
                        BrowserSupport.BLOCKED -> reject(IOException("サイトがこの接続をブロックしています。ブラウザでアクセス状況をご確認ください"))
                        BrowserSupport.MAINTENANCE -> reject(IOException("サイトはメンテナンス中です。後で再試行してください"))
                        BrowserSupport.RATE_LIMITED -> reject(IOException("アクセスの回数制限に達しました。数分待ってから再試行してください"))
                        BrowserSupport.READY -> {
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
