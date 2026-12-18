package eu.kanade.tachiyomi.extension.all.koakuma

import keiyoushi.utils.asJsoup
import keiyoushi.utils.parseAs
import keiyoushi.utils.sha256
import kotlinx.serialization.SerializationException
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException
import kotlin.time.TimeSource

/** Answers the site's Anubis proof-of-work page the way its challenge script does. */
class AnubisInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val response = chain.proceed(request)
        val page = response.anubisPage() ?: return response
        response.close()
        if (request.method != "GET") throw IOException(OPEN_WEBVIEW)

        // the challenge is bound to the page it was served on, after any redirects
        val challenged = response.request.url
        val started = TimeSource.Monotonic.markNow()
        val (nonce, hash) = solve(page.challenge.randomData, page.rules.difficulty)
        val url = challenged.newBuilder()
            .encodedPath(PASS_CHALLENGE_PATH)
            .query(null)
            .addQueryParameter("id", page.challenge.id)
            .addQueryParameter("response", hash)
            .addQueryParameter("nonce", nonce.toString())
            .addQueryParameter("redir", challenged.encodedPath + challenged.encodedQuery?.let { "?$it" }.orEmpty())
            .addQueryParameter("elapsedTime", started.elapsedNow().inWholeMilliseconds.toString())
            .build()

        val passed = chain.proceed(request.newBuilder().url(url).build())
        if (passed.anubisPage() != null) {
            passed.close()
            throw IOException(OPEN_WEBVIEW)
        }
        return passed
    }

    private fun Response.anubisPage(): AnubisPage? {
        if (header("Content-Type")?.startsWith("text/html") != true) return null
        val challenge = peekBody(PEEK_BYTES).string().asJsoup(request.url.toString()).selectFirst("script#anubis_challenge")?.data() ?: return null
        return try {
            challenge.parseAs<AnubisPage>()
        } catch (e: SerializationException) {
            throw IOException(OPEN_WEBVIEW, e)
        }
    }

    // sha256(randomData + nonce) with `difficulty` leading zero hex digits
    private fun solve(randomData: String, difficulty: Int): Pair<Long, String> {
        var nonce = 0L
        while (true) {
            val hash = "$randomData$nonce".sha256()
            if (hash.hasLeadingZeroNibbles(difficulty)) return nonce to hash.toHexString()
            nonce++
        }
    }

    private fun ByteArray.hasLeadingZeroNibbles(count: Int): Boolean {
        for (i in 0 until count) {
            val byte = this[i / 2].toInt() and 0xff
            val nibble = if (i % 2 == 0) byte shr 4 else byte and 0x0f
            if (nibble != 0) return false
        }
        return true
    }

    companion object {
        private const val PASS_CHALLENGE_PATH = "/.within.website/x/cmd/anubis/api/pass-challenge"
        private const val PEEK_BYTES = 16L * 1024
        private const val OPEN_WEBVIEW = "Open in WebView to pass the site's check"
    }
}
