package eu.kanade.tachiyomi.extension.ru.rutoki

import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException

/** Retries a failed image on the reader's mirror hosts, in the reader's order */
class ImageHostInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val host = request.url.host
        if (!host.startsWith(PRIMARY_PREFIX)) return chain.proceed(request)

        val hosts = listOf(host, MIRROR_PREFIX + host.removePrefix(PRIMARY_PREFIX), FALLBACK_HOST)
        var failure: IOException? = null
        hosts.forEachIndexed { index, candidate ->
            val response = try {
                chain.proceed(request.newBuilder().url(request.url.newBuilder().host(candidate).build()).build())
            } catch (e: IOException) {
                failure = e
                return@forEachIndexed
            }
            if (response.isSuccessful || index == hosts.lastIndex) return response
            response.close()
        }
        throw failure!!
    }
}

private const val PRIMARY_PREFIX = "cdn2."
private const val MIRROR_PREFIX = "mx1."
private const val FALLBACK_HOST = "cdn.mangaturbo.com"
