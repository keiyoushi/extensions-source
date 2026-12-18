package eu.kanade.tachiyomi.extension.all.mangafire

import android.util.Base64
import keiyoushi.utils.aesDecrypt
import keiyoushi.utils.aesGcm
import keiyoushi.utils.decodeHex
import keiyoushi.utils.hmacSha256
import keiyoushi.utils.inflate
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes

class VrfSigner {

    fun interceptor(): Interceptor = Interceptor { chain ->
        val request = chain.request()
        val url = request.url

        if (!url.encodedPath.startsWith("/api/")) {
            return@Interceptor chain.proceed(request)
        }

        // Number of 10-minute periods since the epoch, in base 36
        val period = (Clock.System.now().epochSeconds / 10.minutes.inWholeSeconds).toString(36)
        val target = url.encodedPath + url.encodedQuery?.let { "?$it" }.orEmpty()
        val mac = "$period\n$target".hmacSha256(SIGN_KEY)
        val vrf = "utl.$period." + Base64.encodeToString(mac, Base64.URL_SAFE or Base64.NO_WRAP).take(16)

        val response = chain.proceed(
            request.newBuilder()
                .url(url.newBuilder().addQueryParameter("vrf", vrf).build())
                .build(),
        )
        if (response.header("x-enc") != "1") {
            return@Interceptor response
        }

        // 12-byte IV, then AES-GCM over raw deflate
        val body = response.body.bytes()
        val json = body.copyOfRange(IV_SIZE, body.size)
            .aesDecrypt(aesGcm(DATA_KEY, body.copyOf(IV_SIZE)))
            .inflate(nowrap = true)
        response.newBuilder().body(json.toResponseBody(JSON_MEDIA_TYPE)).build()
    }

    companion object {
        private val SIGN_KEY = "094a0f89c9824dc1c39867de5ad376c0173f4f48554d3bed808732de70132e96".decodeHex()
        private val DATA_KEY = "b60ceae8b003f9d2e44e28cd96bc90b041c675b05a2062bbad46032ee2783ec7".decodeHex()
        private const val IV_SIZE = 12
        private val JSON_MEDIA_TYPE = "application/json".toMediaType()
    }
}
