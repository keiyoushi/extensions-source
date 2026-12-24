package eu.kanade.tachiyomi.extension.tr.mangatr

import android.content.res.Resources
import app.cash.quickjs.QuickJs
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonRequestBody
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.FormBody
import okhttp3.Response
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.time.Clock

/**
 * The reader API of the site's layout-engine.js: a handshake (a small script to evaluate and a
 * proof of work) yields a session key, which signs requests and encrypts their responses.
 */
@OptIn(ExperimentalEncodingApi::class)
class UiSync(private val post: suspend (mode: String, body: okhttp3.RequestBody, headers: Map<String, String>) -> Response) {

    private class Session(val key: ByteArray, val clockSkew: Long)

    private var session: Session? = null

    private val lock = Mutex()

    suspend fun pages(ref: String): List<PageDto> = lock.withLock {
        val pages = mutableListOf<PageDto>()
        while (true) {
            val batch = request("panels", ref, pages.size).parseAs<PagesDto>()
            if (batch.version != VERSION) throw Exception(SITE_CHANGED)
            val added = batch.pages.filter { it.index >= pages.size }
            pages += added
            if (batch.all == 1 || added.isEmpty()) break
        }
        pages
    }

    private suspend fun request(mode: String, ref: String, offset: Int, retry: Boolean = true): String {
        val current = session ?: handshake().also { session = it }
        val timestamp = Clock.System.now().epochSeconds + current.clockSkew
        val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(current.key, "HmacSHA256")) }
        val signature = mac.doFinal("$mode:$ref:$offset:1:$timestamp".encodeToByteArray())
            .joinToString("") { "%02x".format(it.toInt() and 0xFF) }
        val headers = mapOf("X-Ui-Ts" to timestamp.toString(), "X-Ui-Sig" to signature)

        post(mode, PagesRequestDto(ref, offset, 1).toJsonRequestBody(), headers).use { response ->
            // The session expired, or belongs to cookies that have changed since
            if (response.code == 401 && retry) {
                session = null
            } else {
                if (!response.isSuccessful) throw Exception("Sayfa listesi alınamadı (HTTP ${response.code})")
                val blob = response.body.bytes()
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(current.key, "AES"), GCMParameterSpec(128, blob, 0, IV_SIZE))
                return cipher.doFinal(blob, IV_SIZE, blob.size - IV_SIZE).decodeToString()
            }
        }
        return request(mode, ref, offset, retry = false)
    }

    private suspend fun handshake(): Session {
        val challenge = post("init", FormBody.Builder().add("has_key", "0").build(), emptyMap()).use { it.parseAs<InitDto>() }
        val answer = QuickJs.create().use { it.evaluate("String((function(){${challenge.script}})())") } as String

        val digest = MessageDigest.getInstance("SHA-256")
        var nonce = 0
        var proof: ByteArray
        while (true) {
            proof = digest.digest("${challenge.salt}:$answer:$nonce".encodeToByteArray())
            if (proof.leadingZeroBits() >= challenge.bits) break
            if (++nonce > MAX_NONCE) throw Exception(SITE_CHANGED)
        }

        val metrics = Resources.getSystem().displayMetrics
        val probe = "${(metrics.widthPixels / metrics.density).toInt()}x${(metrics.heightPixels / metrics.density).toInt()}" +
            ":${Runtime.getRuntime().availableProcessors()}:1"
        val body = VerifyDto(answer, nonce.toString(), probe, challenge.salt).toJsonRequestBody()
        val verified = post("verify", body, emptyMap()).use { it.parseAs<VerifiedDto>() }

        val masked = Base64.Default.decode(verified.key)
        val key = ByteArray(masked.size) { (masked[it].toInt() xor proof[it].toInt()).toByte() }
        val skew = if (verified.serverTime > 0) verified.serverTime - Clock.System.now().epochSeconds else 0L
        return Session(key, skew)
    }

    private fun ByteArray.leadingZeroBits(): Int {
        val zeros = takeWhile { it.toInt() == 0 }.size
        if (zeros == size) return size * 8
        return zeros * 8 + Integer.numberOfLeadingZeros(this[zeros].toInt() and 0xFF) - 24
    }

    @Serializable
    private class InitDto(
        @SerialName("c") val script: String,
        @SerialName("s") val salt: String,
        @SerialName("b") val bits: Int = 10,
    )

    @Serializable
    private class VerifyDto(
        val a: String,
        val p: String,
        val g: String,
        val s: String,
    )

    @Serializable
    private class VerifiedDto(
        @SerialName("k") val key: String,
        @SerialName("st") val serverTime: Long = 0,
    )

    @Serializable
    private class PagesRequestDto(val r: String, val o: Int, val p: Int)

    @Serializable
    private class PagesDto(
        @SerialName("v") val version: Int,
        val all: Int = 0,
        val pages: List<PageDto>,
    )

    @Serializable
    class PageDto(
        @SerialName("i") val index: Int,
        @SerialName("u") val url: String,
        @SerialName("x") val key: String,
        @SerialName("n") val counter: String,
    )

    companion object {
        private const val VERSION = 17
        private const val IV_SIZE = 12
        private const val MAX_NONCE = 500_000
        private const val SITE_CHANGED = "Site yapısı değişmiş; eklentinin güncellenmesi gerekiyor."
    }
}
