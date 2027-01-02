package eu.kanade.tachiyomi.extension.de.nichtlustig

import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.buffer
import okio.source
import java.io.IOException

internal const val COVER_HOST = "127.0.0.1"

/** Serves the bundled cover from APK assets for the local dummy cover URL. */
internal class CoverInterceptor : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.url.host != COVER_HOST) return chain.proceed(request)

        val coverStream = javaClass.getResourceAsStream("/assets/cover.jpg")
            ?: throw IOException("Cover-Asset nicht gefunden: /assets/cover.jpg")

        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(coverStream.source().buffer().asResponseBody("image/jpeg".toMediaType()))
            .build()
    }
}
