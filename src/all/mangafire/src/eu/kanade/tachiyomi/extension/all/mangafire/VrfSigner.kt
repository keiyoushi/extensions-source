package eu.kanade.tachiyomi.extension.all.mangafire

import android.util.Base64
import eu.kanade.tachiyomi.network.HttpException
import keiyoushi.network.Fetch
import keiyoushi.network.fetch
import keiyoushi.utils.aesDecrypt
import keiyoushi.utils.aesGcm
import keiyoushi.utils.decodeHex
import keiyoushi.utils.hmacSha256
import keiyoushi.utils.inflate
import keiyoushi.utils.parseAs
import keiyoushi.utils.runWebViewBlocking
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.ResponseBody.Companion.toResponseBody
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes

class VrfSigner(private val client: () -> OkHttpClient) {

    @Serializable
    private class Keys(val prefix: String, val sign: String, val data: String) {
        @Transient
        val readAt = Clock.System.now()
    }

    fun interceptor(): Interceptor = Interceptor { chain ->
        val request = chain.request()
        val url = request.url

        if (!url.encodedPath.startsWith("/api/")) {
            return@Interceptor chain.proceed(request)
        }

        val keys = synchronized(Companion) { siteKeys ?: readKeys(chain).also { siteKeys = it } }

        // Number of 10-minute periods since the epoch, in base 36
        val period = (Clock.System.now().epochSeconds / 10.minutes.inWholeSeconds).toString(36)
        val target = url.encodedPath + url.encodedQuery?.let { "?$it" }.orEmpty()
        val mac = "$period\n$target".hmacSha256(keys.sign.decodeHex())
        val vrf = "${keys.prefix}.$period." + Base64.encodeToString(mac, Base64.URL_SAFE or Base64.NO_WRAP).take(16)

        val response = chain.proceed(
            request.newBuilder()
                .url(url.newBuilder().addQueryParameter("vrf", vrf).build())
                .build(),
        )
        if (response.code == 403) {
            // The site may have changed its keys: the next request reads them again, at most once every 10 minutes
            synchronized(Companion) { siteKeys = siteKeys?.takeIf { Clock.System.now() - it.readAt < 10.minutes } }
        }
        if (response.header("x-enc") != "1") {
            return@Interceptor response
        }

        // 12-byte IV, then AES-GCM over raw deflate
        val body = response.body.bytes()
        val json = body.copyOfRange(IV_SIZE, body.size)
            .aesDecrypt(aesGcm(keys.data.decodeHex(), body.copyOf(IV_SIZE)))
            .inflate(nowrap = true)
        response.newBuilder().body(json.toResponseBody(JSON_MEDIA_TYPE)).build()
    }

    private fun readKeys(chain: Interceptor.Chain): Keys {
        val request = chain.request()
        val origin = "https://${request.url.host}"
        val home = chain.proceed(
            request.newBuilder().url("$origin/").removeHeader("Accept").fetch(Fetch.DOCUMENT).build(),
        ).use { response ->
            if (!response.isSuccessful) throw HttpException(response.code)
            response.body.string()
        }
        return runWebViewBlocking<String>(chain.call()) {
            userAgent = request.header("User-Agent").orEmpty()
            interceptRequest { if (it.isForMainFrame) null else proxyRequest(it, client()) }
            webMessageBridge("bridge", setOf(origin)) { resolve(it) }
            loadData("$origin/", keysPage(SCRIPT_REGEX.find(home)!!.value))
        }.parseAs()
    }

    private fun keysPage(script: String) = """
        <script type="module">
            const keys = {};
            const importKey = SubtleCrypto.prototype.importKey;
            SubtleCrypto.prototype.importKey = function (format, key, algorithm) {
                keys[algorithm.name ?? algorithm] = Array.from(new Uint8Array(key), (byte) => byte.toString(16).padStart(2, '0')).join('');
                return importKey.apply(this, arguments);
            };
            const site = await import('$script');
            const sign = Object.values(site).find((value) => typeof value === 'function' && value.length === 2);
            const { url } = await sign({ url: location.origin + '/api/v2/me' }, (config) => config.url);
            const prefix = new URL(url).searchParams.get('vrf').split('.')[0];
            bridge.postMessage(JSON.stringify({ prefix, sign: keys['HMAC'], data: keys['AES-GCM'] }));
        </script>
    """

    companion object {
        // Shared by the sources of every language
        private var siteKeys: Keys? = null

        private val SCRIPT_REGEX = Regex("""https:[^"]+/polyfill-[^"]+\.js""")
        private const val IV_SIZE = 12
        private val JSON_MEDIA_TYPE = "application/json".toMediaType()
    }
}
