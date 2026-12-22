package eu.kanade.tachiyomi.extension.en.bakaloli

import android.util.Base64
import android.webkit.CookieManager
import keiyoushi.lib.webviewpatch.ensureNativeWebApis
import keiyoushi.lib.webviewpatch.stripRequestedWith
import keiyoushi.utils.WebViewScope
import keiyoushi.utils.applicationContext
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
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/** Sends the client's requests from pages on the site's origin, in a WebView. */
internal class WebViewInterceptor(
    private val baseUrl: String,
    private val userAgent: () -> String,
) : Interceptor {

    private val imageScript = javaClass.getResource("/assets/image.js")!!.readText()
    private val listScript = javaClass.getResource("/assets/list.js")!!.readText()

    private var listedAt = Instant.DISTANT_PAST

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        // One at a time, as each may show the site to the user
        request.body?.let { body ->
            val listing = Buffer().also(body::writeTo).readUtf8()
            return synchronized(this) { list(chain.call(), listing) }.toResponse(request)
        }
        val sentAt = Clock.System.now()
        val response = image(chain)
        // A cover isn't worth showing the site over the app
        if (response.code != 403 || request.url.encodedPath.startsWith(SITE_FILES)) return response
        synchronized(this) {
            // Requests that failed together share one listing
            if (listedAt < sentAt) list(chain.call(), ROOT_LISTING)
        }
        return image(chain)
    }

    /** Lists a folder, in a new session when the site refuses the current one. */
    private fun list(call: Call, listing: String): Answer = try {
        val answer = list(call, listing, 15.seconds)
        if (answer.status == 403) {
            SESSION_COOKIES.forEach { CookieManager.getInstance().setCookie(baseUrl, "$it=; Max-Age=0; Path=/; Secure") }
            list(call, listing, 3.seconds)
        } else {
            answer
        }
    } finally {
        listedAt = Clock.System.now()
    }

    /** Lists a folder from the site's index, shown to the user when it takes longer than [patience] to open. */
    private fun list(call: Call, listing: String, patience: Duration): Answer = runWebViewBlocking<String>(call, 1.minutes) {
        setUp()
        webMessageBridge(BRIDGE, setOf(baseUrl)) { message -> resolve(message) }
        val opened = AtomicBoolean()
        interceptRequest { request ->
            // Only the index has these
            if (request.url.path.orEmpty().startsWith(SITE_FILES) && opened.compareAndSet(false, true)) {
                evaluateJs("($listScript)(\"$BRIDGE\", ${listing.toJsonString()})")
            }
            null
        }
        onReceivedError { request, error ->
            if (request.isForMainFrame) reject(IOException(error.description.toString()))
        }
        onPageFinished {
            // The renderer in use was launched without it, and keeps running until the app restarts
            if (!opened.get()) evaluateJs("'Notification' in window") { if (it == "false") reject(IOException("Restart the app and try again")) }
        }
        loadUrl("$baseUrl/")
        delay(patience)
        if (!showToUser()) throw IOException("Try again in a few minutes and pass the site's verification")
        // Shown again when its screen goes away, such as on a rotation
        poll { showToUser() }
    }.parseAs()

    /** Loads an image from a blank page. */
    private fun image(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val answer = runWebViewBlocking<String>(chain.call(), 2.minutes) {
            setUp()
            webMessageBridge(BRIDGE, setOf(baseUrl)) { message -> resolve(message) }
            onPageFinished { evaluateJs("($imageScript)(\"$BRIDGE\", ${request.url.toString().removePrefix(baseUrl).toJsonString()})") }
            loadData(baseUrl, """<link rel="icon" href="data:,">""")
        }
        // Parsed off the main thread, as an image can be several MB
        return answer.parseAs<Answer>().toResponse(request)
    }

    private suspend fun WebViewScope<*>.setUp() {
        // Before the WebView's first renderer launches
        ensureNativeWebApis(applicationContext)
        // Match the app's User-Agent to the WebView engine's Chrome version.
        val appUa = this@WebViewInterceptor.userAgent()
        userAgent = CHROME_REGEX.find(userAgent)?.value?.let { CHROME_REGEX.replace(appUa, it) } ?: appUa
        stripRequestedWith()
    }

    @Serializable
    private class Answer(
        val status: Int = 0,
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
        private val ROOT_LISTING = ListRequestDto("get", ListItemsDto("/", 1)).toJsonString()
        private val SESSION_COOKIES = listOf("__cf_key", "__Host-cf_key")
        private val CHROME_REGEX = Regex("""Chrome/\d+""")
    }
}
