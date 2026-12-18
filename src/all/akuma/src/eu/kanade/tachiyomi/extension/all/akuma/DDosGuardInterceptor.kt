package eu.kanade.tachiyomi.extension.all.akuma

import keiyoushi.network.DEFAULT_CACHE_CONTROL
import keiyoushi.network.Fetch
import keiyoushi.network.fetch
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

class DDosGuardInterceptor(private val client: OkHttpClient) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val response = chain.proceed(request)

        if (response.code != 403 || response.header("Server") != "ddos-guard") {
            return response
        }

        val hasCookie = client.cookieJar.loadForRequest(request.url).any { it.name == "__ddg2_" && it.value.isNotEmpty() }
        if (hasCookie) {
            return response
        }

        response.close()
        fetchCookie(request.url)

        return chain.proceed(request)
    }

    // The check script's id request, whose answer sets __ddg2_ in the cookie jar
    private fun fetchCookie(url: HttpUrl) {
        val wellKnown = client.newCall(
            Request.Builder()
                .url(WELL_KNOWN_URL)
                .cacheControl(DEFAULT_CACHE_CONTROL)
                .fetch(Fetch.SCRIPT)
                .build(),
        )
            .execute().body.string()
            .substringAfter("'", "")
            .substringBefore("'", "")
        client.newCall(
            Request.Builder()
                .url(url.resolve(wellKnown)!!)
                .cacheControl(DEFAULT_CACHE_CONTROL)
                .fetch(Fetch.XHR)
                .build(),
        ).execute().close()
    }

    companion object {
        private const val WELL_KNOWN_URL = "https://check.ddos-guard.net/check.js"
    }
}
