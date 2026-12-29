package eu.kanade.tachiyomi.extension.zh.renta

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException
import kotlin.time.Clock

// Page links work until the end of the hour after theirs, while the app keeps them in its page list cache.
// The volume and its access are in the url fragment.
class SignedImageInterceptor(private val getImageUrls: suspend (id: String, access: Access) -> List<String>) : Interceptor {

    private val lock = Mutex()

    private var lastVolume: Pair<String, List<HttpUrl>>? = null

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val response = chain.proceed(request)
        val volume = request.url.fragment
        if (response.code != 403 || volume == null || request.url.hour == null) return response
        response.close()

        val url = try {
            runBlocking { freshUrl(volume, request.url) }
        } catch (e: Exception) {
            throw e as? IOException ?: IOException(e.message, e)
        }
        return chain.proceed(request.newBuilder().url(url).build())
    }

    // Pages loading at the same time share the new links
    private suspend fun freshUrl(volume: String, expired: HttpUrl): HttpUrl = lock.withLock {
        fun find(urls: List<HttpUrl>) = urls.firstOrNull { it.encodedPath == expired.encodedPath }

        val lastUrl = lastVolume?.takeIf { it.first == volume }?.let { find(it.second) }
        if (lastUrl != null && lastUrl.hour!! >= Clock.System.now().epochSeconds / 3600 - 1) return lastUrl

        val (id, access) = volume.split("/")
        val urls = getImageUrls(id, Access.valueOf(access)).map { it.toHttpUrl() }
        lastVolume = volume to urls
        find(urls) ?: throw IOException("找不到此頁，請清除章節快取")
    }

    private val HttpUrl.hour get() = queryParameter("b")?.toLong()
}
