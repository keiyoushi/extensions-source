package eu.kanade.tachiyomi.extension.ja.drecomics

import keiyoushi.utils.aesCbc
import keiyoushi.utils.aesDecrypt
import okhttp3.Interceptor
import okhttp3.Response
import okio.IOException
import kotlin.io.encoding.Base64

class ImageInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val response = chain.proceed(request)
        val fragment = request.url.fragment

        if (!response.isSuccessful && request.url.host == "cdn.drecomi-plus.jp") {
            throw IOException("This service can only be used from Japan.")
        }

        if (fragment.isNullOrEmpty() || !fragment.contains(":")) return response

        val (key, iv) = fragment.split(":")
        val keyBytes = Base64.Mime.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL).decode(key)
        val ivBytes = Base64.Mime.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL).decode(iv)
        return response.aesDecrypt(aesCbc(keyBytes, ivBytes))
    }
}
