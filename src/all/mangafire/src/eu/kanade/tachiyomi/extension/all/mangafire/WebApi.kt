package eu.kanade.tachiyomi.extension.all.mangafire

import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.utils.asJsoup
import keiyoushi.utils.parseAs
import keiyoushi.utils.runWebView
import keiyoushi.utils.toJsonString
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.JsonElement
import okhttp3.CacheControl
import okhttp3.Headers
import okhttp3.OkHttpClient
import org.jsoup.nodes.DataNode
import java.io.IOException
import kotlin.time.Duration.Companion.seconds

/**
 * Calls the site's `/api/v2` through its own scripts in a WebView: every request needs a token made by
 * obfuscated code, and every reply comes back encrypted.
 */
class WebApi(
    private val baseUrl: String,
    private val client: OkHttpClient,
    private val headers: () -> Headers,
) {
    private val script by lazy { javaClass.getResource("/assets/bridge.js")!!.readText() }

    // Each call loads a page in its own WebView
    private val permits = Semaphore(2)

    suspend fun get(path: String): JsonElement = getAll(listOf(path)).single()

    suspend fun getAll(paths: List<String>): List<JsonElement> = permits.withPermit {
        val headers = headers()
        val document = client.get(baseUrl, headers, Fetch.DOCUMENT, CacheControl.FORCE_NETWORK).asJsoup()
        // Keep the site's scripts but not the app itself, which would boot and send its own requests
        document.select("script[type=module][src*=/main-], link[rel=modulepreload][href*=/main-]").remove()
        document.body().appendElement("script")
            .attr("type", "module")
            .appendChild(DataNode(script.replace("__PATHS__", paths.toJsonString())))

        val reply = runWebView<String>(timeout = 60.seconds) {
            userAgent = headers["User-Agent"].orEmpty()
            blockImages = true
            webMessageBridge(BRIDGE_NAME, setOf(baseUrl)) { resolve(it) }
            loadData(document.location(), document.outerHtml())
        }.parseAs<BridgeReply>()

        reply.error?.let { throw IOException(it) }
        reply.results.zip(paths) { result, path -> result.body(path) }
    }

    companion object {
        private const val BRIDGE_NAME = "mfBridge"
    }
}
