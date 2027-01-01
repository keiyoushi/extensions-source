package eu.kanade.tachiyomi.extension.pt.remangas

import keiyoushi.utils.hmacSha256
import okhttp3.Interceptor
import okhttp3.Response
import kotlin.time.Clock

/**
 * Signs requests to the app's mobile API host, the only requirement the server enforces for an
 * anonymous chapter's pages.
 */
class AppSigner : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (!request.url.host.equals(API_HOST, ignoreCase = true)) {
            return chain.proceed(request)
        }

        val timestamp = Clock.System.now().epochSeconds.toString()
        val signature = sign(timestamp, request.method, request.url.encodedPath)

        val signed = request.newBuilder()
            .header("Accept", "application/json")
            .header("X-Signature", signature)
            .header("X-Timestamp", timestamp)
            .header("X-Site-ID", SITE_ID)
            .header("X-App-Version", APP_VERSION)
            .header("X-Catalog-Language", CATALOG_LANGUAGE)
            .build()

        return chain.proceed(signed)
    }

    companion object {
        const val API_HOST = "xodneo.site"
        const val API_BASE = "https://$API_HOST"
        private const val SITE_ID = "00000000-0000-0000-0000-000000000003"
        private const val APP_VERSION = "2.0.6"
        private const val CATALOG_LANGUAGE = "pt-br"

        // HMAC key is the UTF-8 bytes of this hex string, not its decoded bytes.
        private val SECRET = "d6e9d68312aec904225d4aedaeff9dc27eb84ee0294db3c4d5272b775eb8a723"
            .encodeToByteArray()

        fun sign(timestamp: String, method: String, path: String): String {
            val digest = (timestamp + method + path).hmacSha256(SECRET)
            return "mob." + digest.toHexString()
        }
    }
}
