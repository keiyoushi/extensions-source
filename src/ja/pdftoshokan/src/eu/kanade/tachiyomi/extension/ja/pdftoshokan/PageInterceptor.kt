package eu.kanade.tachiyomi.extension.ja.pdftoshokan

import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import java.io.FileNotFoundException

/** Answers the store's page addresses with the page's image. */
internal class PageInterceptor(private val store: VolumeStore, private val host: String, private val restore: suspend (HttpUrl) -> Unit) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.url.host != host || request.url.pathSegments.getOrNull(2) != "volume" || request.url.fragment?.toIntOrNull() == null) return chain.proceed(request)
        val page = try {
            store.page(request.url, chain.call()::isCanceled)
        } catch (_: FileNotFoundException) {
            runBlocking { restore(request.url) }
            store.page(request.url, chain.call()::isCanceled)
        } ?: return chain.proceed(request)
        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(page.image.asResponseBody(VolumeFormat.AVIF, page.length))
            .build()
    }
}
