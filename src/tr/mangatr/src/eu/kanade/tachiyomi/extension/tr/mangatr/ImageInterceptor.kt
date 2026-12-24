package eu.kanade.tachiyomi.extension.tr.mangatr

import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.ByteString.Companion.decodeBase64
import java.io.IOException
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Page images are "MT17" + 4 bytes + the AES-CTR encrypted file; the page list holds the key. */
class ImageInterceptor : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val fragment = request.url.fragment?.takeIf { it.startsWith(PREFIX) } ?: return chain.proceed(request)

        val response = chain.proceed(request)
        if (!response.isSuccessful) return response
        val (key, counter) = fragment.removePrefix(PREFIX).split(':').map { it.decodeBase64()!!.toByteArray() }
        val data = response.use { it.body.bytes() }
        if (data.size <= HEADER_SIZE || data.decodeToString(0, MAGIC.length) != MAGIC) throw IOException(PAGE_FAILED)

        val cipher = Cipher.getInstance("AES/CTR/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(counter))
        val image = cipher.doFinal(data, HEADER_SIZE, data.size - HEADER_SIZE)
        return response.newBuilder()
            .body(image.toResponseBody("image/webp".toMediaType()))
            .build()
    }

    companion object {
        private const val PREFIX = "mt17:"
        private const val MAGIC = "MT17"
        private const val HEADER_SIZE = 8
        private const val PAGE_FAILED = "Sayfa yüklenemedi; bölümü yeniden açıp tekrar deneyin."

        fun imageUrl(page: UiSync.PageDto) = "${page.url}#$PREFIX${page.key}:${page.counter}"
    }
}
