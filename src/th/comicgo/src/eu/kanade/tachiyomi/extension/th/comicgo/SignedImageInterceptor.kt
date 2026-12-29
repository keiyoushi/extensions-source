package eu.kanade.tachiyomi.extension.th.comicgo

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes

// Links to members-first pages expire after about 30 minutes, while the app keeps them in its page list cache.
// The url fragment is "<chapter slug>/<page index>": image paths can change once a chapter is public.
class SignedImageInterceptor(private val getImageUrls: suspend (chapterSlug: String) -> List<HttpUrl>) : Interceptor {

    private val lock = Mutex()

    private val refreshed = mutableMapOf<String, SignedChapter>()

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val fragment = request.url.fragment
        val response = chain.proceed(request)
        if (response.code != 403 || fragment == null || request.url.queryParameter("verify") == null) return response
        response.close()

        val url = try {
            runBlocking { freshUrls(fragment.substringBefore("/")) }[fragment.substringAfter("/").toInt()]
        } catch (e: Exception) {
            throw e as? IOException ?: IOException(e.message, e)
        }
        return chain.proceed(request.newBuilder().url(url).build())
    }

    // Pages loading at the same time share the new links
    private suspend fun freshUrls(slug: String): List<HttpUrl> = lock.withLock {
        refreshed[slug]?.takeIf { Clock.System.now() - it.fetchedAt < REFRESH_REUSE }?.let { return it.urls }
        getImageUrls(slug).also { refreshed[slug] = SignedChapter(it) }
    }

    private class SignedChapter(val urls: List<HttpUrl>) {
        val fetchedAt = Clock.System.now()
    }
}

private val REFRESH_REUSE = 5.minutes
