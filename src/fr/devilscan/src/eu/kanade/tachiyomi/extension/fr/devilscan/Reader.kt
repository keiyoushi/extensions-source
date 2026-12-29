package eu.kanade.tachiyomi.extension.fr.devilscan

import keiyoushi.utils.aesCtr
import keiyoushi.utils.aesDecrypt
import keiyoushi.utils.aesGcm
import keiyoushi.utils.array
import keiyoushi.utils.parseAs
import keiyoushi.utils.sha256
import keiyoushi.utils.string
import keiyoushi.utils.stringOrNull
import kotlinx.serialization.json.JsonArray
import okhttp3.Interceptor
import okhttp3.Response
import kotlin.io.encoding.Base64

private val base64 = Base64.UrlSafe.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL)

/**
 * Decrypts `[[[url, key], ...], nextTicket]` into image urls and the ticket of the next batch, null after the last one.
 * An encrypted image has its key in the url fragment, for [ImageInterceptor].
 */
internal fun decryptBatch(batch: String, ticket: String): Pair<List<String>, String?> {
    val bytes = base64.decode(batch)
    val (pages, nextTicket) = bytes.copyOfRange(12, bytes.size)
        .aesDecrypt(aesGcm(ticket.sha256(), bytes.copyOf(12)))
        .decodeToString()
        .parseAs<JsonArray>()

    // An unencrypted image comes as just [url]
    val urls = pages.array.map { page -> page.array.joinToString("#") { it.string } }
    return urls to nextTicket.stringOrNull
}

class ImageInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val response = chain.proceed(request)
        val fragment = request.url.fragment
        if (fragment == null || !response.isSuccessful) return response

        val key = base64.decode(fragment)
        return response.aesDecrypt(aesCtr(key.copyOf(16), key.copyOfRange(16, 32)))
    }
}
