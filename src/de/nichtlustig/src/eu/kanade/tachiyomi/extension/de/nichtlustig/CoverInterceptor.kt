package eu.kanade.tachiyomi.extension.de.nichtlustig

import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.IOException

internal const val COVER_HOST = "127.0.0.1"

/**
 * Serviert das im APK mitgelieferte Cover direkt aus dem Assets-Verzeichnis, damit die
 * Extension keine Abhängigkeit von einem fremden Bildhoster hat. Die Cover-URL der
 * Extension zeigt auf diese lokale Dummy-Adresse; Requests an [COVER_HOST] beantwortet
 * dieser Interceptor mit den Asset-Bytes, ohne ins Netz zu gehen.
 */
internal class CoverInterceptor : Interceptor {

    private val coverBytes: ByteArray by lazy {
        javaClass.getResourceAsStream("/assets/cover.jpg")?.readBytes()
            ?: throw IOException("Cover-Asset nicht gefunden: /assets/cover.jpg")
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.url.host != COVER_HOST) return chain.proceed(request)

        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_0)
            .code(200)
            .message("")
            .body(coverBytes.toResponseBody("image/jpeg".toMediaType()))
            .build()
    }
}
