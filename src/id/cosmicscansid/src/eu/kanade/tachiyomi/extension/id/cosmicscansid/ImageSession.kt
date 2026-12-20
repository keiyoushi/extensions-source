package eu.kanade.tachiyomi.extension.id.cosmicscansid

import android.util.Base64
import keiyoushi.lib.ece.Ece
import keiyoushi.utils.aesDecrypt
import keiyoushi.utils.aesGcm
import keiyoushi.utils.hmacSha256
import keiyoushi.utils.readUShortBigEndian
import keiyoushi.utils.xorInPlace
import java.math.BigInteger
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import javax.crypto.KeyAgreement
import kotlin.time.Clock

internal class ImageSession(
    private val sessionId: String,
    private val signKey: ByteArray,
    private val maskKey: ByteArray,
    val pageCount: Int,
    private val version: Int,
    private val deviceKey: PrivateKey,
) {
    // Display page to the index the server serves it under
    private val realIndices: IntArray = run {
        val traps = if (version >= 2) trapIndices(pageCount) else emptyList()
        val order = if (version == 3) shuffledOrder(pageCount) else IntArray(pageCount) { it }
        val inverse = IntArray(pageCount).also { inv -> order.forEachIndexed { i, page -> inv[page] = i } }
        IntArray(pageCount) { page -> traps.fold(inverse[page]) { index, trap -> if (trap <= index) index + 1 else index } }
    }

    fun token(slug: String, page: Int): String {
        val index = realIndices[page]
        val masked = "$slug:$index:${Clock.System.now().toEpochMilliseconds()}".encodeToByteArray().xorInPlace(maskKey)
        val token = "$sessionId.${masked.hmacSha256(signKey).base64Url()}.${masked.base64Url()}"
        if (version != 3) return token
        val signature = Signature.getInstance("SHA256withECDSA").run {
            initSign(deviceKey)
            update(masked)
            sign()
        }
        return "$token.${signature.derToRaw().base64Url()}"
    }

    private fun trapIndices(count: Int): List<Int> {
        if (count < 3) return emptyList()
        val hash = "trap".encodeToByteArray().hmacSha256(signKey)
        return List(1 + hash.uByte(0) % 2) { 1 + hash.readUShortBigEndian(1 + 2 * it) % (count - 1) }.distinct().sorted()
    }

    private fun shuffledOrder(count: Int): IntArray {
        val stream = generateSequence(0, Int::inc)
            .flatMap { "shuf|$it".encodeToByteArray().hmacSha256(signKey).asSequence() }
            .take(2 * count)
            .toList()
            .toByteArray()
        val order = IntArray(count) { it }
        for (i in count - 1 downTo 1) {
            val j = stream.readUShortBigEndian(2 * i) % (i + 1)
            order[i] = order[j].also { order[j] = order[i] }
        }
        return order
    }

    private fun ByteArray.uByte(at: Int): Int = this[at].toInt() and 0xFF

    // DER ECDSA signature to the raw r || s WebCrypto produces
    private fun ByteArray.derToRaw(): ByteArray {
        val rLength = uByte(3)
        val r = copyOfRange(4, 4 + rLength)
        val s = copyOfRange(6 + rLength, 6 + rLength + uByte(5 + rLength))
        return BigInteger(1, r).toFixed() + BigInteger(1, s).toFixed()
    }
}

// Key pairs the site's reader sends with each image session
internal class ImageSessionKeys {
    private val exchange = newKeyPair()

    private val device = newKeyPair()

    val publicKey: String = Ece.publicKeyToRaw(exchange.public as ECPublicKey).base64Url()

    val deviceKey: String = device.public.encoded.base64Url()

    fun open(session: SealedImageSession, fallbackPageCount: Int): ImageSession {
        val sealed = session.sealed
        val shared = KeyAgreement.getInstance("ECDH").run {
            init(exchange.private)
            doPhase(Ece.rawToPublicKey(sealed.publicKey.decodeBase64Url()), true)
            generateSecret()
        }
        val sessionId = session.sessionId.encodeToByteArray()
        val cipher = aesGcm(Ece.hkdf(shared, sessionId, HKDF_INFO, 32), sealed.nonce.decodeBase64Url())
            .apply { updateAAD(sessionId) }
        val plain = sealed.ciphertext.decodeBase64Url().aesDecrypt(cipher)
        require(plain.size == 64 || plain.size == 66) { "Sesi gambar tidak valid, coba muat ulang bab" }
        val pageCount = if (plain.size == 66) plain.readUShortBigEndian(64) else fallbackPageCount
        require(pageCount > 0) { "Sesi gambar tidak valid, coba muat ulang bab" }
        return ImageSession(
            sessionId = session.sessionId,
            signKey = plain.copyOfRange(0, 32),
            maskKey = plain.copyOfRange(32, 64),
            pageCount = pageCount,
            version = session.version,
            deviceKey = device.private,
        )
    }

    companion object {
        private val HKDF_INFO = "cosmic-img-axis".encodeToByteArray()

        private fun newKeyPair(): KeyPair = KeyPairGenerator.getInstance("EC")
            .apply { initialize(ECGenParameterSpec("secp256r1")) }
            .generateKeyPair()
    }
}

private fun BigInteger.toFixed(): ByteArray = toByteArray().takeLast(32).toByteArray().let { ByteArray(32 - it.size) + it }

private fun ByteArray.base64Url(): String = Base64.encodeToString(this, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)

private fun String.decodeBase64Url(): ByteArray = Base64.decode(this, Base64.URL_SAFE)
