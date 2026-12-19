package eu.kanade.tachiyomi.extension.ja.pdftoshokan

import android.os.SystemClock
import android.view.MotionEvent
import android.webkit.WebResourceResponse
import keiyoushi.utils.NativeWebViewApi
import keiyoushi.utils.parseAs
import keiyoushi.utils.runWebView
import keiyoushi.utils.toJsonString
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.ByteArrayInputStream
import java.io.IOException
import kotlin.time.Duration.Companion.seconds

internal class VolumeFile(val url: HttpUrl, val userAgent: String)

/**
 * The site's firewall only lets decode.php through for a real tap on the read button, and decode.php hands the viewer
 * an opaque token, so the viewer is left to run and its request for the volume file is caught.
 */
internal class VolumeDecoder(private val baseUrl: String, private val userAgent: String) {

    private val baseHost = baseUrl.toHttpUrl().host

    @OptIn(NativeWebViewApi::class)
    suspend fun decode(titleUrl: String, label: String): VolumeFile? = runWebView<VolumeFile?>(timeout = 90.seconds) {
        CHROME_VERSION_REGEX.find(userAgent)?.groupValues?.get(1)?.let { version ->
            userAgent = chromiumUserAgent(this@VolumeDecoder.userAgent, version)
        }
        val browserUserAgent = userAgent
        // The firewall turns away requests that name the app, which WebView does unless told otherwise
        configureRequestedWith(baseUrl)
        var pendingChecks = 0
        onPageStarted {
            pendingChecks = 0
        }
        // Only the site, its challenge and the viewer's reader library load: ads hijack the page
        interceptRequest { request ->
            val url = request.url.toString().toHttpUrlOrNull() ?: return@interceptRequest emptyResponse()
            when {
                url.host == baseHost -> null
                url.host == "challenges.cloudflare.com" || url.host.endsWith(".challenges.cloudflare.com") ||
                    url.host == "ca1.cloudflarecaptcha.com" || url.host == "ca2.cloudflarecaptcha.com" || url.host in VIEWER_LIBRARY_HOSTS -> null
                url.host.endsWith(".$baseHost") && url.pathSegments.last().substringAfterLast('.', "") !in ASSET_EXTENSIONS -> {
                    resolve(VolumeFile(url, browserUserAgent))
                    emptyResponse()
                }
                else -> emptyResponse()
            }
        }

        val bridge = List(12) { ('a'..'z').random() }.joinToString("")
        webMessageBridge(bridge, setOf(baseUrl)) { message ->
            if (message == MISSING) {
                resolve(null)
            } else {
                val (x, y, width) = message.split(',').map(String::toFloat)
                withNativeWebView { view ->
                    val scale = view.width / width
                    val time = SystemClock.uptimeMillis()
                    for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                        val event = MotionEvent.obtain(time, time + if (action == MotionEvent.ACTION_UP) 50 else 0, action, x * scale, y * scale, 0)
                        try {
                            view.dispatchTouchEvent(event)
                        } finally {
                            event.recycle()
                        }
                    }
                }
            }
        }
        injectAtDocumentStart(pressReadScript(bridge, label), setOf(baseUrl))

        poll(1.seconds) {
            evaluateJs(STATE_JS) { json ->
                val state = json.parseAs<String?>()
                when (state) {
                    // The overlay parks on an Activity change; repeated shows keep it on the current reader.
                    PENDING -> if (++pendingChecks >= 8 && !showToUser() && pendingChecks >= 30) {
                        reject(IOException("サイトの確認が必要です。作品をWebViewで開いてから再試行してください"))
                    }
                    RATE_LIMITED -> reject(IOException("アクセスの回数制限に達しました。数分待ってから再試行してください"))
                    BLOCKED -> reject(IOException("サイトにブロックされました。作品をWebViewで開いてから再試行してください"))
                    MAINTENANCE -> reject(IOException("サイトはメンテナンス中です。後で再試行してください"))
                    READY -> {
                        pendingChecks = 0
                        hideFromUser()
                    }
                }
            }
        }
        loadUrl(titleUrl, mapOf("Referer" to "$baseUrl/"))
    }

    private fun pressReadScript(bridge: String, label: String) = """
        (() => {
            if (window.top !== window || !location.pathname.startsWith('/manga/')) return;
            document.addEventListener('DOMContentLoaded', () => {
                // A firewall page also occupies /manga; wait for the actual title before touching its controls.
                if (!document.querySelector('h1.entry-title')) return;
                // The first read tap opens an ad unless the site's timer, keyed by a hash of the UA and language, says one just did
                const raw = navigator.userAgent + navigator.language;
                let hash = 0;
                for (let i = 0; i < raw.length; i++) { hash = ((hash << 5) - hash) + raw.charCodeAt(i); hash |= 0; }
                localStorage.setItem('vi4' + Math.abs(hash), Date.now());
                // Wait for the site's own handler to restore the last read volume first, then pick ours
                setTimeout(() => {
                    const select = document.querySelector('select.vi13');
                    const button = document.querySelector('.vi12');
                    const option = select && [...select.options].find(o => o.text.trim() === ${label.toJsonString()});
                    if (!option || !button) return window.$bridge.postMessage('$MISSING');
                    select.value = option.value;
                    button.scrollIntoView({ block: 'center' });
                    setTimeout(() => {
                        const r = button.getBoundingClientRect();
                        window.$bridge.postMessage((r.left + r.width / 2) + ',' + (r.top + r.height / 2) + ',' + innerWidth);
                    }, 300);
                }, 500);
            });
        })();
    """.trimIndent()

    private fun emptyResponse() = WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))

    private companion object {
        const val MISSING = "__missing__"
        const val PENDING = "__pending__"
        const val RATE_LIMITED = "__rate_limited__"
        const val BLOCKED = "__blocked__"
        const val MAINTENANCE = "__maintenance__"
        const val READY = "__ready__"

        const val STATE_JS = """(() => {
            if (location.pathname === '/maintenance.html') return '$MAINTENANCE';
            if (location.pathname === '/ban.html') return '$BLOCKED';
            if (document.readyState !== 'loading' && (document.querySelector('h1.entry-title') || (location.pathname === '/decode.php' && document.title === 'Alice'))) return '$READY';
            if (document.readyState === 'loading') return null;
            const nav = performance.getEntriesByType('navigation')[0];
            if (nav && nav.responseStatus === 429) return '$RATE_LIMITED';
            return '$PENDING';
        })()"""

        val ASSET_EXTENSIONS = setOf("js", "css", "png", "jpg", "jpeg", "gif", "svg", "webp", "ico", "woff", "woff2")

        // Script hosts the viewer loads its PDF reader from
        val VIEWER_LIBRARY_HOSTS = setOf("cdnjs.cloudflare.com", "cdn.jsdelivr.net", "ajax.googleapis.com", "unpkg.com")
    }
}
