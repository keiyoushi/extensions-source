package eu.kanade.tachiyomi.extension.all.mangafire

import android.content.SharedPreferences
import android.util.Base64
import keiyoushi.utils.WebViewTimeoutException
import keiyoushi.utils.aesDecrypt
import keiyoushi.utils.aesGcm
import keiyoushi.utils.decodeHex
import keiyoushi.utils.hmacSha256
import keiyoushi.utils.inflate
import keiyoushi.utils.parseAs
import keiyoushi.utils.runWebViewBlocking
import keiyoushi.utils.toJsonString
import kotlinx.serialization.Serializable
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.IOException
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeMark
import kotlin.time.TimeSource

class VrfSigner(
    private val preferences: SharedPreferences,
    private val client: () -> OkHttpClient,
) : Interceptor {

    @Serializable
    private class Keys(val prefix: String, val sign: String, val data: String)

    @Volatile
    private var keys = preferences.getString(KEYS_PREF, null)?.parseAs<Keys>() ?: DEFAULT_KEYS

    private var retryAt: TimeMark? = null

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (!request.url.encodedPath.startsWith("/api/")) {
            return chain.proceed(request)
        }

        val used = keys
        val response = chain.proceed(request.sign(used))
        if (response.code != 403 || "invalid_token" !in response.peekBody(1024).string()) {
            return response.decrypt(used)
        }
        response.close()

        val current = synchronized(this) {
            if (keys === used) {
                if (retryAt?.hasNotPassedNow() == true) throw IOException(KEYS_ERROR)
                keys = readKeys(chain)
                preferences.edit().putString(KEYS_PREF, keys.toJsonString()).apply()
            }
            keys
        }
        return chain.proceed(request.sign(current)).decrypt(current)
    }

    private fun Request.sign(keys: Keys): Request {
        // Number of 10-minute periods since the epoch, in base 36
        val period = (Clock.System.now().epochSeconds / 10.minutes.inWholeSeconds).toString(36)
        val target = url.encodedPath + url.encodedQuery?.let { "?$it" }.orEmpty()
        val mac = "$period\n$target".hmacSha256(keys.sign.decodeHex())
        val vrf = "${keys.prefix}.$period." + Base64.encodeToString(mac, Base64.URL_SAFE or Base64.NO_WRAP).take(16)
        return newBuilder().url(url.newBuilder().addQueryParameter("vrf", vrf).build()).build()
    }

    private fun Response.decrypt(keys: Keys): Response {
        if (header("x-enc") != "1") {
            return this
        }

        // 12-byte IV, then AES-GCM over raw deflate
        val data = body.bytes()
        val json = data.copyOfRange(IV_SIZE, data.size)
            .aesDecrypt(aesGcm(keys.data.decodeHex(), data.copyOf(IV_SIZE)))
            .inflate(nowrap = true)
        return newBuilder().body(json.toResponseBody(JSON_MEDIA_TYPE)).build()
    }

    private fun readKeys(chain: Interceptor.Chain): Keys {
        val request = chain.request()
        val origin = "https://${request.url.host}"
        return try {
            runWebViewBlocking<String>(chain.call()) {
                userAgent = request.header("User-Agent").orEmpty()
                interceptRequest { if (it.isForMainFrame) null else proxyRequest(it, client()) }
                webMessageBridge("bridge", setOf(origin)) { resolve(it) }
                loadData("$origin/", READ_KEYS)
            }.parseAs()
        } catch (e: WebViewTimeoutException) {
            throw IOException(KEYS_ERROR, e)
        } finally {
            // Leaving the screen cancels the read: the next request starts a new one right away
            if (!chain.call().isCanceled()) {
                retryAt = TimeSource.Monotonic.markNow() + READ_RETRY
            }
        }
    }

    companion object {
        private val DEFAULT_KEYS = Keys(
            prefix = "bss",
            sign = "ab5fafa92a2fd78868564e96b5e8998c7e5c712456f877343b7ab2c4ea99e802",
            data = "fd1e30c3f0f86c0abffaa9cbf6b438aba00cfaf91b35c9ea74121091f9f96211",
        )
        private const val KEYS_PREF = "site_keys"
        private const val KEYS_ERROR = "Couldn't read the site's keys, try again later"
        private val READ_RETRY = 5.minutes
        private const val IV_SIZE = 12
        private val JSON_MEDIA_TYPE = "application/json".toMediaType()

        private const val READ_KEYS = """
            <script type="module">
                const keys = {};
                const importKey = SubtleCrypto.prototype.importKey;
                SubtleCrypto.prototype.importKey = function (format, key, algorithm) {
                    keys[algorithm.name ?? algorithm] = Array.from(new Uint8Array(key), (byte) => byte.toString(16).padStart(2, '0')).join('');
                    return importKey.apply(this, arguments);
                };
                const home = await fetch('/').then((response) => response.text());
                const site = await import(home.match(/https:[^"]+\/polyfill-[^"]+\.js/)[0]);
                const sign = Object.values(site).find((value) => typeof value === 'function' && value.length === 2);
                const { url } = await sign({ url: location.origin + '/api/v2/me' }, (config) => config.url);
                const prefix = new URL(url).searchParams.get('vrf').split('.')[0];
                bridge.postMessage(JSON.stringify({ prefix, sign: keys['HMAC'], data: keys['AES-GCM'] }));
            </script>
        """
    }
}
