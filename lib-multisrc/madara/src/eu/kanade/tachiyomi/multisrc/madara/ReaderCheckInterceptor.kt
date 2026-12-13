package eu.kanade.tachiyomi.multisrc.madara

import keiyoushi.network.Fetch
import keiyoushi.network.fetch
import keiyoushi.utils.asJsoup
import keiyoushi.utils.getTurnstileToken
import keiyoushi.utils.parseAs
import keiyoushi.utils.sha256
import keiyoushi.utils.toJsonRequestBody
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

internal class ReaderCheckInterceptor(private val errorMessage: String) : Interceptor {

    private var verifiedAt: TimeSource.Monotonic.ValueTimeMark? = null

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val sentAt = TimeSource.Monotonic.markNow()
        val response = chain.proceed(request)
        if (response.code != SERVICE_UNAVAILABLE) return closeWelcomeCards(chain, response)
        val html = response.peekBody(PEEK_SIZE).string().takeIf { VERIFY_PATH in it } ?: return response
        val document = html.asJsoup(request.url.toString())
        val siteKey = document.selectFirst(".cf-turnstile[data-sitekey]")?.attr("data-sitekey") ?: return response
        val endpoint = ENDPOINT.find(html)?.groupValues?.get(1)?.parseAs<String>()?.toHttpUrlOrNull() ?: return response
        response.close()
        synchronized(this) {
            if (verifiedAt.let { it == null || it < sentAt }) {
                val token = try {
                    runBlocking { getTurnstileToken(request.url.toString(), siteKey) }
                } catch (e: Exception) {
                    throw e as? IOException ?: IOException(e.message, e)
                }
                val body = TurnstileVerify(token).toJsonRequestBody()
                val verify = request.newBuilder().url(endpoint).post(body).fetch(Fetch.XHR.from(request.url)).build()
                chain.proceed(verify).close()
                verifiedAt = TimeSource.Monotonic.markNow()
            }
        }
        val retry = chain.proceed(request)
        if (retry.code == SERVICE_UNAVAILABLE && retry.peekBody(PEEK_SIZE).string().contains(VERIFY_PATH)) {
            retry.close()
            throw IOException(errorMessage)
        }
        return closeWelcomeCards(chain, retry)
    }

    private fun closeWelcomeCards(chain: Interceptor.Chain, first: Response): Response {
        val request = chain.request()
        var response = first
        var cards = Int.MAX_VALUE
        while (true) {
            if (response.body.contentType()?.subtype != "html") return response
            val html = response.peekBody(PEEK_SIZE).string().takeIf { FORM_CLASS in it } ?: return response
            val forms = html.asJsoup(request.url.toString()).select("form.$FORM_CLASS")
            val form = forms.first() ?: return response
            if (forms.size >= cards) return response
            cards = forms.size
            val proof = form.selectFirst("input[name=mpo_welcome_w]") ?: return response
            val stamp = form.selectFirst("input[name=mpo_welcome_t]")?.attr("value") ?: return response
            val bits = proof.attr("data-bits").toIntOrNull() ?: return response
            val dwell = form.attr("data-dwell").toLongOrNull() ?: return response
            val body = FormBody.Builder().apply {
                form.select("input[name]").forEach { input ->
                    add(input.attr("name"), if (input == proof) solveChallenge(stamp, bits) else input.attr("value"))
                }
            }.build()
            Thread.sleep(dwell.seconds.inWholeMilliseconds)
            response.close()
            response = chain.proceed(request.newBuilder().post(body).fetch(Fetch.DOCUMENT.from(request.url)).build())
        }
    }

    private fun solveChallenge(seed: String, difficulty: Int): String = generateSequence(0L) { it + 1 }
        .first { nonce -> "$seed|$nonce".sha256().leadingZeroBits() >= difficulty }
        .toString()

    private fun ByteArray.leadingZeroBits(): Int {
        val index = indexOfFirst { it != 0.toByte() }
        if (index == -1) return size * 8
        return index * 8 + Integer.numberOfLeadingZeros(this[index].toInt() and 0xFF) - 24
    }

    @Serializable
    private class TurnstileVerify(@SerialName("cf_token") val cfToken: String)

    companion object {
        private const val FORM_CLASS = "mpo-welcome-actions"
        private const val SERVICE_UNAVAILABLE = 503
        private const val VERIFY_PATH = "turnstile-verify"
        private val ENDPOINT = Regex("""endpoint\s*=\s*("[^"]+")""")
        private const val PEEK_SIZE = 64L * 1024
    }
}
