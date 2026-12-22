package eu.kanade.tachiyomi.extension.en.neonichiban

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException
import kotlin.time.Clock

// Page links expire after about an hour, while the app keeps them in its page list cache.
// The issue id is in the url fragment.
class SignedImageInterceptor(private val getImageUrls: suspend (issueId: String) -> List<String>) : Interceptor {

    private val lock = Mutex()

    private var lastIssue: Pair<String, List<HttpUrl>>? = null

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val response = chain.proceed(request)
        val issueId = request.url.fragment
        if (response.code != 403 || issueId == null) return response
        response.close()

        val url = try {
            runBlocking { freshUrl(issueId, request.url) }
        } catch (e: Exception) {
            throw e as? IOException ?: IOException(e.message, e)
        }
        return chain.proceed(request.newBuilder().url(url).build())
    }

    // Pages loading at the same time share the new links
    private suspend fun freshUrl(issueId: String, expired: HttpUrl): HttpUrl = lock.withLock {
        fun find(urls: List<HttpUrl>) = urls.firstOrNull { it.encodedPath == expired.encodedPath }

        val lastUrl = lastIssue?.takeIf { it.first == issueId }?.let { find(it.second) }
        if (lastUrl != null && lastUrl.queryParameter("Expires")!!.toLong() > Clock.System.now().epochSeconds) return lastUrl

        val urls = getImageUrls(issueId).map { it.toHttpUrl() }
        lastIssue = issueId to urls
        find(urls)
            ?: throw IOException("Page not found, log in via WebView or clear the chapter cache")
    }
}
