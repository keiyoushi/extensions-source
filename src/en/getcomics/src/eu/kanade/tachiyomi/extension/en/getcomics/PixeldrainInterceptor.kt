package eu.kanade.tachiyomi.extension.en.getcomics

import okhttp3.Interceptor
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import java.util.concurrent.Semaphore

/** Keeps range requests to Pixeldrain within the downloads it allows a visitor at once, each until its body is read. */
class PixeldrainInterceptor : Interceptor {
    private val downloads = Semaphore(MAX_DOWNLOADS)

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.url.host != PIXELDRAIN_HOST || request.header("Range") == null) return chain.proceed(request)

        downloads.acquire()
        try {
            val response = chain.proceed(request)
            val body = response.body
            return response.newBuilder().body(Buffer().apply { writeAll(body.source()) }.asResponseBody(body.contentType())).build()
        } finally {
            downloads.release()
        }
    }
}

const val PIXELDRAIN_HOST = "pixeldrain.com"

private const val MAX_DOWNLOADS = 3
