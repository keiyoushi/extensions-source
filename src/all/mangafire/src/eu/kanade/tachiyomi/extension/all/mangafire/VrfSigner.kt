package eu.kanade.tachiyomi.extension.all.mangafire

import android.os.SystemClock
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
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import kotlin.time.Duration.Companion.minutes

class VrfSigner(private val client: () -> OkHttpClient) {

    @Serializable
    private class Keys(val prefix: String, val sign: String, val data: String)

    fun interceptor(): Interceptor = Interceptor { chain ->
        val request = chain.request()
        val url = request.url

        if (!url.encodedPath.startsWith("/api/")) {
            return@Interceptor chain.proceed(request)
        }

        var keys = synchronized(Companion) { siteKeys ?: readKeys(chain).also { siteKeys = it } }
        var response = chain.proceed(sign(request, keys))

        // The keys change with the site's daily rebuild: read them again (unless another request already did) and retry once
        if (response.isKeyRetired()) {
            response.close()
            val used = keys
            keys = synchronized(Companion) { siteKeys?.takeIf { it !== used } ?: readKeys(chain).also { siteKeys = it } }
            response = chain.proceed(sign(request, keys))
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

    private fun sign(request: Request, keys: Keys): Request {
        val url = request.url
        // Number of 10-minute periods since the epoch, in base 36
        val period = ((SystemClock.elapsedRealtime() + serverTimeOffset) / 10.minutes.inWholeMilliseconds).toString(36)
        val target = url.encodedPath + url.encodedQuery?.let { "?$it" }.orEmpty()
        val mac = "$period\n$target".hmacSha256(keys.sign.decodeHex())
        val vrf = "${keys.prefix}.$period." + Base64.encodeToString(mac, Base64.URL_SAFE or Base64.NO_WRAP).take(16)
        return request.newBuilder()
            .url(url.newBuilder().addQueryParameter("vrf", vrf).build())
            .build()
    }

    private fun Response.isKeyRetired() = code == 403 && peekBody(ERROR_PEEK).string().contains(KEY_RETIRED)

    private fun readKeys(chain: Interceptor.Chain): Keys {
        val request = chain.request()
        val origin = "https://${request.url.host}"
        val home = chain.proceed(
            request.newBuilder().url("$origin/").removeHeader("Accept").fetch(Fetch.DOCUMENT).build(),
        ).use { response ->
            if (!response.isSuccessful) throw HttpException(response.code)
            serverTimeOffset = response.headers.getDate("Date")!!.time - SystemClock.elapsedRealtime()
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

        // The site refuses requests signed with a time more than one period off its own, so the device's clock isn't used
        private var serverTimeOffset = 0L

        private const val ERROR_PEEK = 1024L
        private const val KEY_RETIRED = "\"key_retired\""

        private val SCRIPT_REGEX = Regex("""https:[^"]+/polyfill-[^"]+\.js""")
        private const val IV_SIZE = 12
        private val JSON_MEDIA_TYPE = "application/json".toMediaType()
    }
}
