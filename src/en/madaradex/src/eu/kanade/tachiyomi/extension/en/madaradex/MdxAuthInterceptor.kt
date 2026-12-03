package eu.kanade.tachiyomi.extension.en.madaradex

import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.post
import keiyoushi.utils.asJsoup
import keiyoushi.utils.getTurnstileToken
import keiyoushi.utils.parseAs
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import okhttp3.CacheControl
import okhttp3.FormBody
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import java.io.IOException

internal class MdxAuthInterceptor(
    private val getClient: () -> OkHttpClient,
    private val getHeaders: () -> Headers,
) : Interceptor {
    private val client get() = getClient()
    private val headers get() = getHeaders()

    private val lock = Mutex()

    override fun intercept(chain: Interceptor.Chain): Response = runBlocking { authorize(chain) }

    private suspend fun authorize(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val response = chain.proceed(request)

        if (response.code != 403 || request.url.host != CDN_HOST) return response
        response.close()

        val chapterUrl = request.header("Referer") ?: throw IOException(ERROR)

        lock.withLock {
            // Passed meanwhile for another request
            val passed = chain.proceed(request)
            if (passed.code != 403) return passed
            passed.close()

            try {
                refresh(chapterUrl)
            } catch (e: Exception) {
                throw IOException(ERROR, e)
            }
        }

        val retry = chain.proceed(request)
        if (retry.code == 403) {
            retry.close()
            throw IOException(ERROR)
        }
        return retry
    }

    // The reader's tap gate is client-only, so send its auth request ourselves
    private suspend fun refresh(chapterUrl: String) {
        val claim = client.get(chapterUrl, headers, Fetch.DOCUMENT, CacheControl.FORCE_NETWORK).asJsoup()
            .selectFirst("img[data-mdx-chapter-claim]")!!
            .attr("data-mdx-chapter-claim")
        val authUrl = chapterUrl.toHttpUrl().resolve("/wp-admin/admin-ajax.php")!!

        suspend fun auth(token: String = "", challenge: String = ""): AuthResult {
            val body = FormBody.Builder()
                .add("action", "mdx_image_auth_refresh")
                .add("chapter_claim", claim)
                .add("chapter_challenge", challenge)
                .add("cf-turnstile-response", token)
                .add("manual_verification", "0")
                .build()
            return client.post(authUrl, headers, Fetch.XHR.from(chapterUrl), body, ensureSuccess = false).parseAs()
        }

        var result = auth()
        val challenge = result.data?.challenge
        if (result.data?.verificationRequired == true && challenge != null) {
            val token = getTurnstileToken(chapterUrl, SITE_KEY, action = ACTION, cData = challenge)
            result = auth(token, challenge)
        }
        check(result.success) { "Image auth failed" }
    }

    @Serializable
    private class AuthResult(val success: Boolean = false, val data: AuthData? = null)

    @Serializable
    private class AuthData(val verificationRequired: Boolean = false, val challenge: String? = null)

    companion object {
        private const val CDN_HOST = "cdn.madaradex.org"
        private const val ERROR = "Open chapter in WebView and retry"
        private const val SITE_KEY = "0x4AAAAAAGNLR_CpM-A7cc8i"
        private const val ACTION = "mdx_image_access"
    }
}
