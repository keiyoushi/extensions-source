package eu.kanade.tachiyomi.extension.de.mangatube

import keiyoushi.network.DEFAULT_CACHE_CONTROL
import keiyoushi.network.Fetch
import keiyoushi.network.fetch
import keiyoushi.utils.parseAs
import keiyoushi.utils.readIntBigEndian
import keiyoushi.utils.sha256
import okhttp3.CookieJar
import okhttp3.FormBody
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException

class ChallengeInterceptor(
    private val baseUrl: String,
    private val headers: Headers,
    private val client: OkHttpClient,
    private val cookieJar: CookieJar,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val originalRequest = chain.request()
        // Images come from a CDN without the challenge, and are too big to read into a string
        if (originalRequest.header(CHALLENGE_BYPASSED_HEADER) == "1" || originalRequest.url.host != baseUrl.toHttpUrl().host) {
            return chain.proceed(originalRequest)
        }

        if (originalRequest.url.encodedPath.startsWith("/api/") && needsBootstrap(originalRequest.url)) {
            bootstrapSession()
        }

        val response = chain.proceed(originalRequest)
        val bodyString = response.peekBody(Long.MAX_VALUE).string()
        if (!isChallengePage(bodyString)) {
            return response
        }

        response.close()
        solveChallenge(bodyString)

        return chain.proceed(
            originalRequest.newBuilder()
                .header(CHALLENGE_BYPASSED_HEADER, "1")
                .build(),
        )
    }

    private fun isChallengePage(body: String): Boolean = body.contains("window.__challange") || body.contains("_challange =")

    private fun needsBootstrap(url: HttpUrl): Boolean {
        val cookieNames = cookieJar.loadForRequest(url).map { it.name }.toSet()
        return REQUIRED_API_COOKIES.any { it !in cookieNames }
    }

    private fun bootstrapSession() {
        val response = client.newCall(
            Request.Builder()
                .url(baseUrl)
                .headers(headers)
                .cacheControl(DEFAULT_CACHE_CONTROL)
                .fetch(Fetch.DOCUMENT)
                .build(),
        ).execute()
        val bodyString = response.peekBody(Long.MAX_VALUE).string()
        if (isChallengePage(bodyString)) {
            response.close()
            solveChallenge(bodyString)
            client.newCall(
                Request.Builder()
                    .url(baseUrl)
                    .headers(headers)
                    .cacheControl(DEFAULT_CACHE_CONTROL)
                    .fetch(Fetch.DOCUMENT)
                    .build(),
            ).execute().close()
            return
        }
        response.close()
    }

    private fun solveChallenge(body: String) {
        val challengeStr = CHALLENGE_REGEX.find(body)?.groupValues?.getOrNull(1)
            ?: throw IOException("Challenge payload not found")
        val challenge = challengeStr.parseAs<Challenge>()
        val nonce = solve(challenge.token, challenge.difficulty)
        val challengeHeaders = headers.newBuilder()
            .set("Content-Type", "application/x-www-form-urlencoded")
            .add("x-challange-token", challenge.token)
            .add("x-challange-nonce", nonce.toString())
            .build()

        client.newCall(
            Request.Builder()
                .url("$baseUrl/")
                .headers(challengeHeaders)
                .post(FormBody.Builder().build())
                .fetch(Fetch.DOCUMENT)
                .build(),
        )
            .execute()
            .use { response ->
                if (!response.isSuccessful) {
                    throw IOException("Challenge validation failed: ${response.code}")
                }
            }
    }

    // Proof of work from /challange.js: the first nonce whose SHA-256("$token:$nonce")
    // starts with `difficulty` zero bits.
    private fun solve(token: String, difficulty: Int): Int {
        val shift = 32 - difficulty
        return generateSequence(0) { it + 1 }.first { "$token:$it".sha256().readIntBigEndian(0).toUInt() shr shift == 0u }
    }

    companion object {
        private val CHALLENGE_REGEX = """_challange = (.+?);""".toRegex()
        private val REQUIRED_API_COOKIES = setOf("XSRF-TOKEN", "manga_tube_beta_session", "__mtbpass")
        private const val CHALLENGE_BYPASSED_HEADER = "X-MangaTube-Challenge-Bypassed"
    }
}
