package eu.kanade.tachiyomi.extension.en.batcave

import keiyoushi.lib.ece.Ece
import keiyoushi.utils.aesDecrypt
import keiyoushi.utils.aesEncrypt
import keiyoushi.utils.aesGcm
import keiyoushi.utils.sha256
import kotlinx.serialization.Serializable
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.PublicKey
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.KeyAgreement
import kotlin.io.encoding.Base64
import kotlin.time.Clock

/** An install of the app: the id and P-256 key its requests are signed with. */
@Serializable
class Device(
    val id: String,
    val model: String,
    val osVersion: String,
    val publicKey: String,
    private val privateKey: String,
) {
    fun sign(vararg lines: Any): String {
        val key = KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(Base64.decode(privateKey)))
        return Signature.getInstance("SHA256withECDSA").run {
            initSign(key)
            update(lines.joinToString("\n").encodeToByteArray())
            BASE64_URL.encode(sign())
        }
    }

    companion object {
        fun create(): Device {
            val keyPair = newKeyPair()
            val (model, osVersion) = PHONES.random()
            return Device(
                id = "bc_" + randomBytes(16).toHexString(),
                model = model,
                osVersion = osVersion,
                publicKey = keyPair.public.toPem(),
                privateKey = Base64.encode(keyPair.private.encoded),
            )
        }

        private val PHONES = listOf(
            "samsung SM-S918B" to "15",
            "samsung SM-A546B" to "15",
            "samsung SM-G991B" to "14",
            "Google Pixel 7" to "16",
            "Google Pixel 8" to "16",
            "Xiaomi 2201117TG" to "13",
            "OnePlus CPH2449" to "15",
            "motorola moto g84 5G" to "14",
        )
    }
}

class Stamp(clockOffset: Long) {
    val seconds = Clock.System.now().epochSeconds + clockOffset
    val nonce = randomBytes(16).toHexString()
}

class KeyExchange {
    private val keyPair = newKeyPair()

    val publicKey = keyPair.public.toPem()

    fun session(response: HandshakeResponse, deviceId: String, nonce: String): Session {
        val shared = KeyAgreement.getInstance("ECDH").run {
            init(keyPair.private)
            doPhase(response.serverKey.pemToPublicKey(), true)
            generateSecret()
        }
        val salt = "$deviceId:$nonce:$APP_CERTIFICATE".sha256()
        return Session(
            id = response.sessionId,
            requestKey = Ece.hkdf(shared, salt, "bc-v2-req-b2".encodeToByteArray(), 32),
            responseKey = Ece.hkdf(shared, salt, "bc-v2-resp-b2".encodeToByteArray(), 32),
        )
    }
}

class Session(
    val id: String,
    private val requestKey: ByteArray,
    private val responseKey: ByteArray,
) {
    // A sealed body is the IV, the GCM tag, then the ciphertext
    fun seal(payload: String, stamp: Stamp, path: String): String {
        val iv = randomBytes(IV_SIZE)
        val cipher = aesGcm(requestKey, iv, encrypt = true).apply { updateAAD(associatedData(stamp, path)) }
        val sealed = payload.encodeToByteArray().aesEncrypt(cipher)
        val tagStart = sealed.size - TAG_SIZE
        return BASE64_URL.encode(iv + sealed.copyOfRange(tagStart, sealed.size) + sealed.copyOf(tagStart))
    }

    fun open(body: String, stamp: Stamp): String {
        val sealed = BASE64_URL.decode(body)
        val textStart = IV_SIZE + TAG_SIZE
        val cipher = aesGcm(responseKey, sealed.copyOf(IV_SIZE)).apply { updateAAD(associatedData(stamp, "resp")) }
        return (sealed.copyOfRange(textStart, sealed.size) + sealed.copyOfRange(IV_SIZE, textStart))
            .aesDecrypt(cipher)
            .decodeToString()
    }

    private fun associatedData(stamp: Stamp, target: String) = "$id:${stamp.seconds}:${stamp.nonce}:$target".encodeToByteArray()
}

fun String.sha256Hex(): String = sha256().toHexString()

private fun newKeyPair(): KeyPair = KeyPairGenerator.getInstance("EC").run {
    initialize(ECGenParameterSpec("secp256r1"))
    generateKeyPair()
}

// The server hashes this exact text: 64 characters a line, no newline at the end
private fun PublicKey.toPem(): String = Base64.encode(encoded).chunked(64)
    .joinToString("\n", "$PEM_HEADER\n", "\n$PEM_FOOTER")

private fun String.pemToPublicKey(): PublicKey {
    val encoded = Base64.Mime.decode(substringAfter(PEM_HEADER).substringBefore(PEM_FOOTER))
    return KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(encoded))
}

private fun randomBytes(size: Int) = ByteArray(size).also(SecureRandom()::nextBytes)

const val APP_VERSION = "2.6.29"
const val APP_VERSION_CODE = 53

// SHA-256 of the certificate the app is signed with
const val APP_CERTIFICATE = "cdd291d7e8e9bc04a65adca87e737c120656c33771dd1926fd5e96106abb711b"

private const val PEM_HEADER = "-----BEGIN PUBLIC KEY-----"
private const val PEM_FOOTER = "-----END PUBLIC KEY-----"
private const val IV_SIZE = 12
private const val TAG_SIZE = 16
private val BASE64_URL = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT_OPTIONAL)
