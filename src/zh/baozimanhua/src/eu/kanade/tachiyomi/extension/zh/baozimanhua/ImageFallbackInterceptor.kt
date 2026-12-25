package eu.kanade.tachiyomi.extension.zh.baozimanhua

import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException

object ImageFallbackInterceptor : Interceptor {
    class OriginalImageUrl(val url: HttpUrl)

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val originalUrl = request.tag(OriginalImageUrl::class.java)?.url?.takeIf { it != request.url }
        val response = try {
            chain.proceed(request)
        } catch (e: IOException) {
            if (originalUrl == null || chain.call().isCanceled()) throw e
            return chain.proceed(request.newBuilder().url(originalUrl).build())
        }
        if (originalUrl != null) {
            if (response.isSuccessful || chain.call().isCanceled()) return response
            response.close()
            return chain.proceed(request.newBuilder().url(originalUrl).build())
        }

        // The baozimh.com image origin lags behind the site's CDN for new chapters
        val host = request.url.host
        if (response.code != 404 || !host.endsWith(".baozimh.com") || host == Baozi.IMAGE_RESOURCE_STATIC_TW || request.url.pathSegments.first() != "scomic") {
            return response
        }
        response.close()
        val cdnUrl = request.url.newBuilder().host(host.removeSuffix(".baozimh.com") + ".baozicdn.com").build()
        return chain.proceed(request.newBuilder().url(cdnUrl).build())
    }
}
