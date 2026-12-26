package eu.kanade.tachiyomi.extension.en.mangastash

import android.webkit.CookieManager
import keiyoushi.utils.WebViewTimeoutException
import keiyoushi.utils.runWebViewBlocking
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException

class ImageInterceptor : Interceptor {

    private val lock = Any()

    override fun intercept(chain: Interceptor.Chain): Response = chain.proceedUnlessBlank() ?: synchronized(lock) {
        // Another image may have renewed the session meanwhile
        chain.proceedUnlessBlank() ?: run {
            renewSession(chain)
            chain.proceedUnlessBlank() ?: throw IOException("The site did not send this image, try again later")
        }
    }

    private fun Interceptor.Chain.proceedUnlessBlank(): Response? {
        val response = proceed(request())
        // Instead of an error, the site sends a blank GIF
        if (response.header("Content-Type") != "image/gif" || request().url.encodedPath.endsWith(".gif")) return response
        response.close()
        return null
    }

    private fun renewSession(chain: Interceptor.Chain) {
        val request = chain.request()
        val siteUrl = request.url.resolve("/")!!.toString()
        val cookies = CookieManager.getInstance()
        cookies.setCookie(siteUrl, "$SESSION_COOKIE=; Max-Age=0; Path=/")
        try {
            runWebViewBlocking<Unit>(chain.call()) {
                userAgent = request.header("User-Agent")!!
                blockImages = true
                poll { if ("$SESSION_COOKIE=" in cookies.getCookie(siteUrl).orEmpty()) resolve(Unit) }
                loadUrl(siteUrl)
            }
        } catch (e: WebViewTimeoutException) {
            throw IOException("The site's page did not load, try again later", e)
        }
    }

    companion object {
        private const val SESSION_COOKIE = "mr_iexp"
    }
}
