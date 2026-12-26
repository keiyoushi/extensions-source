package eu.kanade.tachiyomi.extension.fr.onvatrad

import keiyoushi.utils.parseAs
import keiyoushi.zip.range
import keiyoushi.zip.rangeSource
import keiyoushi.zip.readEntry
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.buffer
import java.net.URLConnection

class ZipInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val image = request.url.zipImage() ?: return chain.proceed(request)

        val response = chain.proceed(
            request.newBuilder()
                .url(request.url.newBuilder().fragment(null).build())
                .range(image.dataRange())
                .build(),
        )
        if (!response.isSuccessful) return response

        val body = readEntry(response.rangeSource(), image.compressedSize, image.method).buffer()
        return response.newBuilder()
            .code(200)
            .message("OK")
            .removeHeader("Content-Range")
            .removeHeader("Content-Length")
            .body(body.asResponseBody(URLConnection.guessContentTypeFromName(image.name)?.toMediaTypeOrNull()))
            .build()
    }
}

fun HttpUrl.zipImage(): ZipImage? = fragment?.takeIf { it.startsWith(ZIP_MODE) }?.removePrefix(ZIP_MODE)?.parseAs()

const val ZIP_MODE = "zip="
