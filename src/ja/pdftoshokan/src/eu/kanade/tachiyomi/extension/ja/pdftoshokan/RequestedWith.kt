package eu.kanade.tachiyomi.extension.ja.pdftoshokan

import keiyoushi.utils.WebViewScope
import okhttp3.HttpUrl.Companion.toHttpUrl

internal fun WebViewScope<*>.configureRequestedWith(baseUrl: String) {
    if (originMatchedHeaderSupported) {
        setOriginMatchedHeader("X-Requested-With", "", setOf(baseUrl, "https://*.${baseUrl.toHttpUrl().host}"))
    }
}
