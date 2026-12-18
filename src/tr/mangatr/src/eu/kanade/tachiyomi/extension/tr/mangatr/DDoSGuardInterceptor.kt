package eu.kanade.tachiyomi.extension.tr.mangatr

import keiyoushi.network.DEFAULT_CACHE_CONTROL
import keiyoushi.network.Fetch
import keiyoushi.network.fetch
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

class DDoSGuardInterceptor(private val client: OkHttpClient) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val originalRequest = chain.request()
        val response = chain.proceed(originalRequest)

        // Only the challenge page: other 403s carry "Server: ddos-guard" too
        val isDdosGuard = response.header("Server") == "ddos-guard" &&
            response.peekBody(4096).string().contains("check.ddos-guard.net/check.js")

        if (!isDdosGuard) {
            return response
        }

        response.close()

        val wellKnown = client.newCall(
            Request.Builder()
                .url(WELL_KNOWN_URL)
                .headers(originalRequest.headers)
                .cacheControl(DEFAULT_CACHE_CONTROL)
                .fetch(Fetch.SCRIPT)
                .build(),
        )
            .execute().use {
                it.body.string()
                    .substringAfter("'", "")
                    .substringBefore("'", "")
            }

        if (wellKnown.isNotBlank()) {
            val path = if (wellKnown.startsWith("/")) wellKnown else "/$wellKnown"
            val checkUrl = "${originalRequest.url.scheme}://${originalRequest.url.host}$path"

            // By executing this call, OkHttp's internal CookieJar automatically
            // captures and saves the clearance Set-Cookie to the original host.
            client.newCall(
                Request.Builder()
                    .url(checkUrl)
                    .headers(originalRequest.headers)
                    .cacheControl(DEFAULT_CACHE_CONTROL)
                    .fetch(Fetch.XHR)
                    .build(),
            ).execute().close()
        }

        // Re-execute the original request with the injected cookie applied natively.
        return chain.proceed(originalRequest)
    }

    companion object {
        private const val WELL_KNOWN_URL = "https://check.ddos-guard.net/check.js"
    }
}
