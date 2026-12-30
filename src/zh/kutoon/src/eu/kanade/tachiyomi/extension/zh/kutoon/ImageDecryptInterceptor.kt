package eu.kanade.tachiyomi.extension.zh.kutoon

import keiyoushi.utils.aesCbc
import keiyoushi.utils.aesDecrypt
import keiyoushi.utils.aesDecryptWithPrependedIv
import keiyoushi.utils.decodeHex
import okhttp3.Interceptor
import okhttp3.Response
import kotlin.io.encoding.Base64

// Covers use the static key, chapter pages the key in the url fragment
class ImageDecryptInterceptor : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val response = chain.proceed(request)
        if (!response.isSuccessful || request.url.pathSegments.first() != "image") return response
        val key = request.url.fragment?.decodeHex() ?: STATIC_KEY
        return response.aesDecryptWithPrependedIv(key = key, ivSize = 16)
    }

    companion object {
        private val STATIC_KEY = "6X+b6.E>bsXb}+=N".encodeToByteArray()
        private val WRAP_KEY = "LAWd6KPgCzOtjxGN".encodeToByteArray()

        // A chapter's data-k: IV and the chapter's image key, encrypted with the wrap key
        fun unwrapPageKey(dataK: String): ByteArray {
            val wrapped = Base64.Mime.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL).decode(dataK)
            return wrapped.copyOfRange(16, wrapped.size).aesDecrypt(aesCbc(WRAP_KEY, wrapped.copyOfRange(0, 16)))
        }
    }
}
