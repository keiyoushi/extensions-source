package eu.kanade.tachiyomi.extension.en.crunchyrollmanga

import keiyoushi.utils.aesCtr
import keiyoushi.utils.aesDecrypt
import keiyoushi.utils.decodeHex
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Response

class ImageInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val response = chain.proceed(request)
        val fragment = request.url.fragment
        if (request.url.host != CONTENTS_HOST || fragment == null || !response.isSuccessful) return response

        val (key, iv) = fragment.split(":")
        return response.aesDecrypt(aesCtr(key.decodeHex(), iv.decodeHex() + GCM), MEDIA_TYPE)
    }

    companion object {
        private val MEDIA_TYPE = "image/avif".toMediaType()
        private val GCM = byteArrayOf(0, 0, 0, 2)
    }
}
