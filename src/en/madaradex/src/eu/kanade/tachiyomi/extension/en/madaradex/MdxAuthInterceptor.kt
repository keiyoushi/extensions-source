package eu.kanade.tachiyomi.extension.en.madaradex

import keiyoushi.utils.TURNSTILE_AREA
import keiyoushi.utils.runWebViewBlocking
import keiyoushi.utils.toJsonString
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

internal class MdxAuthInterceptor : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val response = chain.proceed(request)

        if (response.code != 403 || request.url.host != CDN_HOST) return response
        response.close()

        val chapterUrl = request.header("Referer") ?: throw IOException(ERROR)
        val origin = chapterUrl.toHttpUrl().let { "${it.scheme}://${it.host}" }

        synchronized(this) {
            // Passed meanwhile for another request
            val passed = chain.proceed(request)
            if (passed.code != 403) return passed
            passed.close()

            try {
                runWebViewBlocking<Unit>(chain.call(), 15.seconds) {
                    userAgent = request.header("User-Agent")!!
                    javaScriptEnabled = true

                    var authRequested = false

                    interceptRequest {
                        when {
                            it.url?.encodedPath?.endsWith("/admin-ajax.php") == true -> authRequested = true
                            // Auth cookies should be populated once a page is fetched
                            authRequested && it.url?.host == CDN_HOST -> resolve(Unit)
                        }
                        null
                    }

                    var checkSince: TimeMark? = null
                    poll {
                        evaluateJs("document.querySelector(${TURNSTILE_AREA.toJsonString()}) != null") { found ->
                            if (found != "true") return@evaluateJs
                            val since = checkSince ?: TimeSource.Monotonic.markNow().also { checkSince = it }
                            if (since.elapsedNow() > CHECK_GRACE && !showToUser(TURNSTILE_AREA)) reject(IOException(ERROR))
                        }
                    }

                    // The reader only loads images after a tap or a same-tab link handoff
                    injectAtDocumentStart(HANDOFF_SCRIPT, setOf(origin))
                    loadUrl(chapterUrl)
                }
            } catch (e: Exception) {
                throw IOException(ERROR, e)
            }

            val retry = chain.proceed(request)
            if (retry.code == 403) {
                retry.close()
                throw IOException(ERROR)
            }
            return retry
        }
    }

    companion object {
        private const val CDN_HOST = "cdn.madaradex.org"
        private const val ERROR = "Open chapter in WebView and retry"
        private val CHECK_GRACE = 3.seconds
        private const val HANDOFF_SCRIPT = """sessionStorage.setItem("mdx_reader_navigation_v1", JSON.stringify({ url: location.origin + location.pathname + location.search, until: Date.now() + 20000 }))"""
    }
}
