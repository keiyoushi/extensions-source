package eu.kanade.tachiyomi.extension.en.ebookrenta

import keiyoushi.utils.aesDecrypt
import keiyoushi.utils.aesGcm
import keiyoushi.utils.decodeHex
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

// Pages are AES-GCM laid out as iv (12) | tag (16) | ciphertext; the key travels in the URL fragment.
class ImageInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val key = request.url.fragment
        if (key == null || !request.url.encodedPath.endsWith(".bin")) return chain.proceed(request)

        val response = chain.proceed(request)
        if (!response.isSuccessful) return response

        val bin = response.body.bytes()
        val iv = bin.copyOfRange(0, 12)
        val tag = bin.copyOfRange(12, 28)
        val cipherText = bin.copyOfRange(28, bin.size)
        val image = (cipherText + tag).aesDecrypt(aesGcm(key.decodeHex(), iv))

        return response.newBuilder()
            .body(image.toResponseBody(MEDIA_TYPE))
            .build()
    }

    companion object {
        private val MEDIA_TYPE = "image/jpeg".toMediaType()
    }
}
