package eu.kanade.tachiyomi.extension.es.nexusscanlation

import keiyoushi.lib.ece.Ece
import keiyoushi.utils.aesDecrypt
import keiyoushi.utils.aesGcm
import keiyoushi.utils.parseAs
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import javax.crypto.KeyAgreement

private const val CURVE_NAME = "secp256r1"
private const val HKDF_INFO = "nexus:lector:v2:"
private const val PUBLIC_KEY_SIZE = 65

/**
 * ECDH P-256 handshake for protected chapters. The reader's public key goes out in the `X-Rs`
 * header and the server answers with `r`, a blob wrapped for that key. Unwrapping it yields the
 * per-page scramble seeds and the AES keys for RFC 8188-encrypted pages.
 */
internal class Ecies {
    private val keyPair: KeyPair = KeyPairGenerator.getInstance("EC")
        .apply { initialize(ECGenParameterSpec(CURVE_NAME)) }
        .generateKeyPair()

    private val rawPublicKey = Ece.publicKeyToRaw(keyPair.public as ECPublicKey)

    val publicKey: String = Base64.getUrlEncoder().withoutPadding().encodeToString(rawPublicKey)

    /** [wrapped] is the AES-GCM ciphertext followed by the server's raw public key. */
    fun unwrap(wrapped: String, chapterId: String): UnwrappedKeysDto {
        val raw = Base64.getUrlDecoder().decode(wrapped)
        val ciphertextSize = raw.size - PUBLIC_KEY_SIZE
        val serverPublicKey = raw.copyOfRange(ciphertextSize, raw.size)

        val sharedSecret = KeyAgreement.getInstance("ECDH").apply {
            init(keyPair.private)
            doPhase(Ece.rawToPublicKey(serverPublicKey), true)
        }.generateSecret()

        val keyAndIv = Ece.hkdf(sharedSecret, serverPublicKey + rawPublicKey, "$HKDF_INFO$chapterId".toByteArray(), 28)
        val plain = raw.copyOf(ciphertextSize)
            .aesDecrypt(aesGcm(keyAndIv.copyOf(16), keyAndIv.copyOfRange(16, 28)))

        return String(plain, Charsets.UTF_8).parseAs()
    }
}
