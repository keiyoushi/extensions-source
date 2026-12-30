package eu.kanade.tachiyomi.extension.en.madaradex

import android.util.LruCache
import eu.kanade.tachiyomi.network.HttpException
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.post
import keiyoushi.utils.aesDecryptWithPrependedIv
import keiyoushi.utils.aesGcm
import keiyoushi.utils.asJsoup
import keiyoushi.utils.getTurnstileToken
import keiyoushi.utils.parseAs
import keiyoushi.utils.sha256
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.CacheControl
import okhttp3.FormBody
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import org.jsoup.nodes.Document
import java.io.IOException
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import kotlin.io.encoding.Base64
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

// The site reader's image access: a signed grant per chapter, then an encrypted image and its key per page
internal class ReaderInterceptor(
    private val getBaseUrl: () -> String,
    private val getClient: () -> OkHttpClient,
    private val headersBuilder: () -> Headers.Builder,
) : Interceptor {
    private val client get() = getClient()

    private val keys = KeyPairGenerator.getInstance("EC")
        .apply { initialize(ECGenParameterSpec("secp256r1")) }
        .generateKeyPair()

    private val grants = LruCache<String, Grant>(8)
    private val lock = Mutex()
    private var failure: Failure? = null

    fun pageUrl(chapterUrl: String, index: Int): String = chapterUrl.toHttpUrl().newBuilder()
        .host(PAGE_HOST)
        .addPathSegment(index.toString())
        .build()
        .toString()

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.url.host != PAGE_HOST) return chain.proceed(request)
        val index = request.url.pathSegments.last().toInt()
        val chapterUrl = request.url.newBuilder()
            .host(getBaseUrl().toHttpUrl().host)
            .setPathSegment(request.url.pathSize - 1, "")
            .build()
            .toString()
        return try {
            runBlocking { page(chapterUrl, index) }
        } catch (e: IOException) {
            throw e
        } catch (e: Exception) {
            throw IOException(e.message, e)
        }
    }

    private suspend fun page(chapterUrl: String, index: Int): Response {
        val grant = grant(chapterUrl)
        return grant.page(index) ?: grant(chapterUrl, rejected = grant).page(index) ?: throw IOException(ERROR)
    }

    private suspend fun grant(chapterUrl: String, rejected: Grant? = null): Grant = lock.withLock {
        grants[chapterUrl]?.takeIf { it !== rejected && !it.expired }?.let { return it }

        // A cancelled check fails the chapter's other pages for a while instead of asking again for each
        failure?.takeIf { it.chapterUrl == chapterUrl && it.at.elapsedNow() < 10.seconds }?.let { throw it.error }
        try {
            val document = client.get(chapterUrl, headersBuilder().build(), Fetch.DOCUMENT, CacheControl.FORCE_NETWORK).asJsoup()
            authorizeLocked(document)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failure = Failure(chapterUrl, TimeSource.Monotonic.markNow(), e)
            throw e
        }
    }

    suspend fun authorize(document: Document): Int = lock.withLock { authorizeLocked(document).pages.size }

    private suspend fun authorizeLocked(document: Document): Grant {
        val chapterUrl = document.location()
        val config = document.selectFirst("script:containsData(mdxImageProtection)")!!.data()
            .let { it.substring(it.indexOf('{'), it.lastIndexOf('}') + 1) }
            .parseAs<ProtectionConfig>()
        val claim = document.selectFirst("img[data-mdx-chapter-claim]")!!.attr("data-mdx-chapter-claim")

        val origin = getBaseUrl().toHttpUrl().run { "$scheme://$host" }

        suspend fun access(step: String, vararg fields: Pair<String, String>): AccessResponse {
            val body = FormBody.Builder()
                .add("chapter_claim", claim)
                .add("reader_public_key", keys.public.encoded.base64Url())
                .add("reader_step", step)
                .apply { fields.forEach { (name, value) -> add(name, value) } }
                .build()
            val response = client.post(config.refreshUrl, readerHeaders().build(), Fetch.XHR.from(chapterUrl), body, ensureSuccess = false)
            // A refused grant comes as a JSON 403
            if (!response.isSuccessful && (response.code != 403 || response.body.contentType()?.subtype != "json")) {
                response.close()
                throw HttpException(response.code)
            }
            return response.parseAs()
        }

        // A refused proof gets one fresh challenge, as the site's reader does
        repeat(2) { attempt ->
            val begin = access("challenge", "manual_verification" to if (attempt > 0) "1" else "0").data
            val challenge = begin?.challenge ?: throw IOException(ERROR)
            val signature = sign(CHALLENGE_LABEL, origin, claim, challenge)
            val token = if (begin.turnstileRequired) {
                getTurnstileToken(chapterUrl, config.siteKey, action = config.action, cData = signature.sha256().base64Url())
            } else {
                ""
            }
            val result = access(
                "grant",
                "chapter_challenge" to challenge,
                "reader_signature" to signature,
                "cf-turnstile-response" to token,
            )
            if (result.data?.retryChallenge == true && attempt == 0) return@repeat
            val data = result.data?.takeIf { result.success && it.scheme.toString() == config.scheme } ?: throw IOException(ERROR)
            return Grant(chapterUrl, config.imagePrefix, data).also { grants.put(chapterUrl, it) }
        }
        throw IOException(ERROR)
    }

    private suspend fun Grant.page(index: Int): Response? = coroutineScope {
        val (path, ticket) = pages[index]
        val asset = "${cipher.revision}.${cipher.tickets[index]}"
        val imageUrl = getBaseUrl().toHttpUrl().resolve(path)!!
        val cipherUrl = imageUrl.newBuilder()
            .encodedPath(CIPHER_PREFIX + path.removePrefix(imagePrefix))
            .addQueryParameter("mdx_asset", asset)
            .build()

        val encrypted = async { client.get(cipherUrl, readerHeaders().build(), Fetch.XHR.from(chapterUrl), ensureSuccess = false) }
        val keyHeaders = readerHeaders()
            .set("X-MDX-Reader-Grant", token)
            .set("X-MDX-Reader-Proof", proof(path, ticket, asset))
            .set("X-MDX-Cipher-Asset", asset)
            .set("X-MDX-Cipher-Revision", cipher.revisionProof)
            .build()
        val keyResponse = client.post(imageUrl, keyHeaders, Fetch.XHR.from(chapterUrl), EMPTY_BODY, ensureSuccess = false)
        val encryptedResponse = encrypted.await()
        val failed = listOf(keyResponse, encryptedResponse).firstOrNull { !it.isSuccessful }
        if (failed != null) {
            keyResponse.close()
            encryptedResponse.close()
            if (failed.code == 403) return@coroutineScope null
            throw HttpException(failed.code)
        }
        val key = Base64.Mime.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL).decode(keyResponse.body.use { it.string() })
        val decrypted = encryptedResponse.aesDecryptWithPrependedIv(IV_SIZE) { iv -> aesGcm(key, iv) }
        val source = decrypted.body.source()
        val type = IMAGE_TYPES[source.readByte().toInt()]
        decrypted.newBuilder().body(source.asResponseBody(type.toMediaType())).build()
    }

    // The reader's fetch() calls; the server refuses them in cors mode
    private fun readerHeaders() = headersBuilder().set("Sec-Fetch-Mode", "same-origin")

    // timestamp.nonce.ticket.signature, signed over label|grantId|timestamp|nonce|path|asset
    private fun Grant.proof(path: String, ticket: String, asset: String): String {
        val timestamp = now
        val nonce = ByteArray(12).also(SecureRandom()::nextBytes).toHexString()
        return listOf(timestamp, nonce, ticket, sign(PROOF_LABEL, id, timestamp, nonce, path, asset)).joinToString(".")
    }

    private fun sign(vararg parts: Any): String = Signature.getInstance("SHA256withECDSA").run {
        initSign(keys.private)
        update(parts.joinToString("|").encodeToByteArray())
        sign()
    }.base64Url()

    private class Grant(val chapterUrl: String, val imagePrefix: String, data: AccessData) {
        val token = data.grant!!
        val id = token.split('.')[1]
        private val serverTime = data.serverTime!!
        private val expiresAt = data.expiresAt!!
        val pages = data.pages!!
        val cipher = data.cipher!!
        private val received = TimeSource.Monotonic.markNow()
        val now get() = serverTime + received.elapsedNow().inWholeSeconds
        val expired get() = now >= expiresAt - 10
    }

    private class Failure(val chapterUrl: String, val at: TimeSource.Monotonic.ValueTimeMark, val error: Exception)

    private fun ByteArray.base64Url(): String = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT).encode(this)

    companion object {
        private const val PAGE_HOST = "madaradex.invalid"
        private const val CIPHER_PREFIX = "/mdx-reader-cipher/v1/"
        private const val PROOF_LABEL = "reader-cipher-key-v1"
        private const val CHALLENGE_LABEL = "reader-document-challenge-v1"
        private const val IV_SIZE = 12
        private const val ERROR = "Chapter access refused, retry"
        private val EMPTY_BODY = ByteArray(0).toRequestBody()

        // By the decrypted image's first byte
        private val IMAGE_TYPES = listOf("", "image/avif", "image/gif", "image/jpeg", "image/png", "image/webp")
    }
}
