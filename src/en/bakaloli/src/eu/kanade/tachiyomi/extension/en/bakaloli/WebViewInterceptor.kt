package eu.kanade.tachiyomi.extension.en.bakaloli

import android.util.Base64
import keiyoushi.lib.webviewpatch.stripRequestedWith
import keiyoushi.utils.WebViewScope
import keiyoushi.utils.parseAs
import keiyoushi.utils.runWebViewBlocking
import keiyoushi.utils.toJsonString
import kotlinx.coroutines.delay
import kotlinx.serialization.Serializable
import okhttp3.Call
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import java.io.IOException
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/** Sends the client's requests from a blank page on the site's origin, in a WebView. */
internal class WebViewInterceptor(
    private val baseUrl: String,
    private val userAgent: () -> String,
) : Interceptor {

    private val script = javaClass.getResource("/assets/request.js")!!.readText()

    private var openedAt = Instant.DISTANT_PAST

    override fun intercept(chain: Interceptor.Chain): Response {
        val sentAt = Clock.System.now()
        val response = send(chain)
        // A cover isn't worth showing the site over the app
        if (response.code != 403 || chain.request().url.encodedPath.startsWith(SITE_FILES)) return response
        synchronized(this) {
            // Requests that failed together share one opening
            if (openedAt < sentAt) {
                try {
                    openSite(chain.call())
                } finally {
                    openedAt = Clock.System.now()
                }
            }
        }
        return send(chain)
    }

    private fun send(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val path = request.url.toString().removePrefix(baseUrl)
        val body = request.body?.let { Buffer().also(it::writeTo).readUtf8() }
        val answer = runWebViewBlocking<String>(chain.call(), 2.minutes) {
            setUp()
            webMessageBridge(BRIDGE, setOf(baseUrl)) { message -> resolve(message) }
            onPageFinished { evaluateJs("($script)(\"$BRIDGE\", ${path.toJsonString()}, ${body.toJsonString()})") }
            loadData(baseUrl, """<link rel="icon" href="data:,">""")
        }
        // Parsed off the main thread, as an image can be several MB
        return answer.parseAs<Answer>().toResponse(request)
    }

    /** Opens the site until it loads its index, shown to the user when that takes long. */
    private fun openSite(call: Call) = runWebViewBlocking<Unit>(call, 1.minutes) {
        setUp()
        interceptRequest { request ->
            // Only the index has these
            if (request.url.path.orEmpty().startsWith(SITE_FILES)) resolve(Unit)
            null
        }
        onReceivedError { request, error ->
            if (request.isForMainFrame) reject(IOException(error.description.toString()))
        }
        loadUrl("$baseUrl/")
        delay(15.seconds)
        if (!showToUser()) throw IOException("Open in WebView to pass the site's verification")
        // Shown again when its screen goes away, such as on a rotation
        poll { showToUser() }
    }

    private suspend fun WebViewScope<*>.setUp() {
        // Match the app's User-Agent to the WebView engine's Chrome version.
        val chrome = Regex("""Chrome/\d+""")
        val appUa = this@WebViewInterceptor.userAgent()
        userAgent = chrome.find(userAgent)?.value?.let { chrome.replace(appUa, it) } ?: appUa
        stripRequestedWith()
    }

    @Serializable
    private class Answer(
        private val status: Int = 0,
        private val data: String = "",
        private val error: String?,
    ) {
        fun toResponse(request: Request): Response {
            if (error != null) throw IOException(error)
            val type = data.substringAfter("data:").substringBefore(";base64,").toMediaTypeOrNull()
            return Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_2)
                .code(status)
                .message("")
                .body(Base64.decode(data.substringAfter(','), Base64.DEFAULT).toResponseBody(type))
                .build()
        }
    }

    companion object {
        private const val BRIDGE = "bakaloli"
        private const val SITE_FILES = "/_h5ai/"
    }
}
