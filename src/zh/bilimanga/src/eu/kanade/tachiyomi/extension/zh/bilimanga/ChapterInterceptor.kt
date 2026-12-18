package eu.kanade.tachiyomi.extension.zh.bilimanga

import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException

internal class ChapterInterceptor : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val regex = when (request.url.fragment) {
            "prev" -> PREV_URL_REGEX
            "next" -> NEXT_URL_REGEX
            else -> return chain.proceed(request)
        }
        val response = chain.proceed(request.newBuilder().removeHeader("Accept-Encoding").build())
        val path = regex.find(response.peekBody(Long.MAX_VALUE).string())?.groupValues?.get(1)
            ?: run {
                response.close()
                throw IOException("章節鏈接錯誤")
            }
        return response.newBuilder().code(302).header("Location", path.replace(".", "_2.")).build()
    }

    companion object {
        private val PREV_URL_REGEX = Regex("url_previous:'(.*?)'")
        private val NEXT_URL_REGEX = Regex("url_next:'(.*?)'")
    }
}
