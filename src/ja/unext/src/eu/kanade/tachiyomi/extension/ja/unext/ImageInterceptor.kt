package eu.kanade.tachiyomi.extension.ja.unext

import keiyoushi.utils.aesCbc
import keiyoushi.utils.parseAs
import keiyoushi.zip.dataRange
import keiyoushi.zip.fixedLength
import keiyoushi.zip.range
import keiyoushi.zip.readEntry
import okhttp3.Interceptor
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.BufferedSource
import okio.ByteString.Companion.decodeHex
import okio.ByteString.Companion.encodeUtf8
import okio.buffer
import okio.cipherSource
import kotlin.io.encoding.Base64

class ImageInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val fragment = request.url.fragment

        if (fragment == null || !fragment.startsWith("{")) {
            return chain.proceed(request)
        }

        val data = fragment.parseAs<ImageRequestData>()
        val newRequest = request.newBuilder()
            .range(dataRange(data.localHeaderOffset, data.compressedSize))
            .build()

        val response = chain.proceed(newRequest)
        if (!response.isSuccessful) return response

        val key = Base64.Mime.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL).decode(data.key)
        val iv = Base64.Mime.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL).decode(data.iv)
        val cipher = aesCbc(key, iv, padding = false)

        val ciphertext = readEntry(response.body.source(), data.compressedSize, data.method)
        val image = ciphertext.cipherSource(cipher).fixedLength(data.originalFileSize).buffer()
        val body = image.asResponseBody(image.imageMediaType(), data.originalFileSize)

        return response.newBuilder()
            .body(body)
            .build()
    }

    private fun BufferedSource.imageMediaType(): MediaType? = when {
        rangeEquals(8, WEBP_SIGNATURE) -> WEBP_MEDIA_TYPE
        rangeEquals(0, JPEG_SIGNATURE) -> JPEG_MEDIA_TYPE
        rangeEquals(0, PNG_SIGNATURE) -> PNG_MEDIA_TYPE
        else -> OCTET_MEDIA_TYPE
    }

    companion object {
        private val WEBP_SIGNATURE = "WEBP".encodeUtf8()
        private val JPEG_SIGNATURE = "ffd8ff".decodeHex()
        private val PNG_SIGNATURE = "89504e470d0a1a0a".decodeHex()

        private val WEBP_MEDIA_TYPE = "image/webp".toMediaType()
        private val JPEG_MEDIA_TYPE = "image/jpeg".toMediaType()
        private val PNG_MEDIA_TYPE = "image/png".toMediaType()
        private val OCTET_MEDIA_TYPE = "application/octet-stream".toMediaType()
    }
}
