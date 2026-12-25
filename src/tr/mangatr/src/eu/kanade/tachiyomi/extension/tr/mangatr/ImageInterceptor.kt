package eu.kanade.tachiyomi.extension.tr.mangatr

import keiyoushi.utils.aesCtr
import keiyoushi.utils.aesDecrypt
import okhttp3.Interceptor
import okhttp3.Response
import okio.ByteString.Companion.decodeBase64
import java.io.IOException

/** Decrypts page images: "MT17", 4 unused bytes, then the AES-CTR encrypted file. */
class ImageInterceptor : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val fragment = request.url.fragment ?: return chain.proceed(request)

        val response = chain.proceed(request)
        if (!response.isSuccessful) return response

        val source = response.body.source()
        if (!source.request(HEADER_SIZE) || source.readUtf8(4) != MAGIC) {
            response.close()
            throw IOException("Sayfa yüklenemedi; bölüm önbelleğini temizleyip tekrar deneyin.")
        }
        source.skip(4)
        val (key, counter) = fragment.split(':').map { it.decodeBase64()!!.toByteArray() }
        return response.aesDecrypt(aesCtr(key, counter))
    }

    companion object {
        private const val MAGIC = "MT17"
        private const val HEADER_SIZE = 8L
    }
}
