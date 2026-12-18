package eu.kanade.tachiyomi.extension.all.mangafire

import android.util.Base64
import keiyoushi.utils.aesDecrypt
import keiyoushi.utils.aesGcm
import keiyoushi.utils.decodeHex
import keiyoushi.utils.hmacSha256
import keiyoushi.utils.inflate
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import kotlin.time.Clock

class CryptoInterceptor : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        var request = chain.request()
        val url = request.url

        if (url.encodedPath.startsWith("/api/")) {
            val path = url.encodedQuery?.let { "${url.encodedPath}?$it" } ?: url.encodedPath
            val signedUrl = url.newBuilder()
                .addQueryParameter("vrf", sign(path))
                .build()
            request = request.newBuilder().url(signedUrl).build()
        }

        val response = chain.proceed(request)
        if (response.header("x-enc") != "1") return response

        val data = response.body.bytes()
        val json = data.copyOfRange(12, data.size)
            .aesDecrypt(aesGcm(key = AES_KEY, iv = data.copyOf(12)))
            .inflate(nowrap = true)

        return response.newBuilder()
            .body(json.toResponseBody("application/json".toMediaType()))
            .build()
    }

    private fun sign(path: String): String {
        val bucket = (Clock.System.now().epochSeconds / TIME_STEP_SECONDS).toString(36)
        val digest = "$bucket\n$path".hmacSha256(VRF_KEY)

        val signature = Base64.encodeToString(
            digest.copyOf(12),
            Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP,
        )

        return "utl.$bucket.$signature"
    }

    companion object {
        private const val TIME_STEP_SECONDS = 600

        private val VRF_KEY = "094a0f89c9824dc1c39867de5ad376c0173f4f48554d3bed808732de70132e96".decodeHex()
        private val AES_KEY = "b60ceae8b003f9d2e44e28cd96bc90b041c675b05a2062bbad46032ee2783ec7".decodeHex()
    }
}
