package eu.kanade.tachiyomi.extension.ja.pdftoshokan

import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream

internal object BrowserSupport {
    const val PENDING = "__pending__"
    const val RATE_LIMITED = "__rate_limited__"
    const val BLOCKED = "__blocked__"
    const val MAINTENANCE = "__maintenance__"
    const val READY = "__ready__"

    fun isAllowedHost(host: String, baseHost: String): Boolean = host == baseHost ||
        host == "challenges.cloudflare.com" || host.endsWith(".challenges.cloudflare.com") ||
        host == "ca1.cloudflarecaptcha.com" || host == "ca2.cloudflarecaptcha.com" || host in SCRIPT_HOSTS

    // A failed script response can trigger the site's error handlers.
    fun emptyResponse() = WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))

    const val PAGE_STATE = """(() => {
        if (location.pathname === '/maintenance.html') return '$MAINTENANCE';
        if (location.pathname === '/ban.html' || document.querySelector('h1')?.textContent.trim() === 'Access Restricted') return '$BLOCKED';
        if (document.readyState === 'loading') return null;
        const nav = performance.getEntriesByType('navigation')[0];
        if (nav && nav.responseStatus === 429) return '$RATE_LIMITED';
        if (document.querySelector('h1.entry-title') || (location.pathname === '/decode.php' && document.title === 'Alice') || [...document.scripts].some(script => script.textContent.includes('HES_CONFIG'))) return '$READY';
        return '$PENDING';
    })()"""

    private val SCRIPT_HOSTS = setOf("ajax.googleapis.com", "cdnjs.cloudflare.com", "cdn.jsdelivr.net", "unpkg.com")
}
