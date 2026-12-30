package eu.kanade.tachiyomi.extension.all.googledrive

import keiyoushi.utils.parseAs
import keiyoushi.zip.range
import keiyoushi.zip.rangeSource
import keiyoushi.zip.readEntry
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.buffer
import java.net.URLConnection

class ZipInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val fragment = request.url.fragment
        if (fragment == null || request.url.host != DOWNLOAD_HOST) return chain.proceed(request)

        val image = fragment.parseAs<ZipImage>()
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

const val DOWNLOAD_HOST = "drive.usercontent.google.com"
