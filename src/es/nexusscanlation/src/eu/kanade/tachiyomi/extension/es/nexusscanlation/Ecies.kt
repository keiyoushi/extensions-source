package eu.kanade.tachiyomi.extension.es.nexusscanlation

import keiyoushi.lib.ece.Ece
import keiyoushi.utils.aesDecrypt
import keiyoushi.utils.aesGcm
import keiyoushi.utils.parseAs
import java.security.KeyPairGenerator
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import javax.crypto.KeyAgreement
import kotlin.io.encoding.Base64

private const val CURVE_NAME = "secp256r1"
private const val HKDF_INFO = "nexus:lector:v2:"
private const val PUBLIC_KEY_SIZE = 65

internal val base64Url = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT_OPTIONAL)

/**
 * ECDH P-256 handshake for protected chapters. The reader's public key goes out in the `X-Rs`
 * header and the server answers with the per-page scramble seeds and AES keys, wrapped for that key.
 */
internal class Ecies {
    private val keyPair = KeyPairGenerator.getInstance("EC")
        .apply { initialize(ECGenParameterSpec(CURVE_NAME)) }
        .generateKeyPair()

    private val rawPublicKey = Ece.publicKeyToRaw(keyPair.public as ECPublicKey)

    val publicKey: String = base64Url.encode(rawPublicKey)

    /** [wrapped] is the AES-GCM ciphertext followed by the server's raw public key. */
    fun unwrap(wrapped: String, chapterId: String): UnwrappedKeysDto {
        val raw = base64Url.decode(wrapped)
        val ciphertextSize = raw.size - PUBLIC_KEY_SIZE
        val serverPublicKey = raw.copyOfRange(ciphertextSize, raw.size)

        val sharedSecret = KeyAgreement.getInstance("ECDH").apply {
            init(keyPair.private)
            doPhase(Ece.rawToPublicKey(serverPublicKey), true)
        }.generateSecret()

        val keyAndIv = Ece.hkdf(sharedSecret, serverPublicKey + rawPublicKey, "$HKDF_INFO$chapterId".encodeToByteArray(), 28)
        return raw.copyOf(ciphertextSize)
            .aesDecrypt(aesGcm(keyAndIv.copyOf(16), keyAndIv.copyOfRange(16, 28)))
            .decodeToString()
            .parseAs()
    }
}
