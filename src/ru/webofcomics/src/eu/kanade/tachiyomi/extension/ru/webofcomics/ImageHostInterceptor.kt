package eu.kanade.tachiyomi.extension.ru.webofcomics

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

// The site reader's switch between image hosts, with the unreachable ones last
class ImageHostInterceptor : Interceptor {

    private val unreachableHosts = ConcurrentHashMap.newKeySet<String>()

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val url = request.url.toString()
        val prefix = PREFIXES.firstOrNull(url::startsWith)
        val candidates = when {
            prefix != null -> (listOf(prefix) + (PREFIXES - prefix)).map { it + url.removePrefix(prefix) }
            // Its files are on no other host
            request.url.host == "transfer.webofcomics.com" -> listOf(url) + PROXIES.map { it + url }
            else -> return chain.proceed(request)
        }.map { it.toHttpUrl() }.sortedBy { it.host in unreachableHosts }

        candidates.dropLast(1).forEach { candidate ->
            try {
                val response = chain.proceed(request.newBuilder().url(candidate).build())
                if (response.isSuccessful) return response
                response.close()
            } catch (e: IOException) {
                if (chain.call().isCanceled()) throw e
                unreachableHosts += candidate.host
            }
        }
        return chain.proceed(request.newBuilder().url(candidates.last()).build())
    }

    companion object {
        private val PROXIES = listOf(
            "https://proxyforcloud.webofcomics.com/proxy-image?url=",
            "https://proxyreserve.webofcomics.com/proxy-image?url=",
        )
        private val PREFIXES = listOf(
            "https://img.webofcomics.com/",
            "https://imgreserve.webofcomics.com/",
            "https://img-reserve2.webofcomics.com/",
        ) + PROXIES.flatMap { listOf("${it}https://img.webofcomics.com/", "${it}https://img-reserve.webofcomics.com/") }
    }
}
