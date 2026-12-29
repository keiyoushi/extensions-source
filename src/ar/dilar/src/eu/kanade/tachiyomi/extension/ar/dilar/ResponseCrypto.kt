package eu.kanade.tachiyomi.extension.ar.dilar

import keiyoushi.lib.aessiv.Xsalsa20Poly1305
import keiyoushi.lib.ece.Ece
import keiyoushi.utils.aesDecrypt
import keiyoushi.utils.aesGcm
import keiyoushi.utils.hmacSha256
import keiyoushi.utils.sha256
import java.security.KeyPairGenerator
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import javax.crypto.KeyAgreement
import kotlin.io.encoding.Base64

// The site's response envelope (ECIES v17) and the page list inside it (media payload v1)
class ResponseCrypto {
    private val keyPair = KeyPairGenerator.getInstance("EC").apply {
        initialize(ECGenParameterSpec("secp256r1"))
    }.generateKeyPair()

    private val publicKeyRaw = Ece.publicKeyToRaw(keyPair.public as ECPublicKey)

    val publicKey: String = publicKeyRaw.encodeBase64Url()

    fun decrypt(envelope: EnvelopeDto): String {
        if (envelope.version != ENVELOPE_VERSION) throw Exception("إصدار تشفير غير مدعوم (${envelope.version})، حدّث الإضافة")

        val serverKey = envelope.serverKey.decodeBase64Url()
        val iv = envelope.nonce.decodeBase64Url()
        val sharedSecret = KeyAgreement.getInstance("ECDH").run {
            init(keyPair.private)
            doPhase(Ece.rawToPublicKey(serverKey), true)
            generateSecret()
        }

        val salt = iv.withLength().hmacSha256(serverKey + publicKeyRaw)
        val digest = (
            ENVELOPE_LABEL.encodeToByteArray().withLength() +
                ENVELOPE_VERSION.toString().encodeToByteArray().withLength() +
                envelope.epoch.toString().encodeToByteArray().withLength() +
                serverKey.withLength() +
                iv.withLength()
            ).sha256()
        val info = "$ENVELOPE_LABEL|${envelope.epoch}|${digest.encodeBase64Url()}"
        val keyMaterial = Ece.hkdf(sharedSecret, salt, info.encodeToByteArray(), 56)

        return Xsalsa20Poly1305.secretboxOpenEasy(
            envelope.tag.decodeBase64Url() + envelope.ciphertext.decodeBase64Url(),
            nonce = keyMaterial.copyOfRange(32, 56),
            key = keyMaterial.copyOfRange(0, 32),
        ).decodeToString()
    }

    fun decryptAssets(assets: AssetsEncDto, unlockToken: String, mediaToken: String): String {
        val key = Ece.hkdf(
            "$unlockToken|$mediaToken".encodeToByteArray(),
            assets.salt.decodeBase64Url(),
            "$ASSETS_LABEL|${assets.epoch}".encodeToByteArray(),
            32,
        )
        return (assets.ciphertext.decodeBase64Url() + assets.tag.decodeBase64Url())
            .aesDecrypt(aesGcm(key, assets.nonce.decodeBase64Url()))
            .decodeToString()
    }

    private fun ByteArray.withLength() = byteArrayOf((size ushr 8).toByte(), size.toByte()) + this

    private fun String.decodeBase64Url() = Base64.UrlSafe.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL).decode(this)

    private fun ByteArray.encodeBase64Url() = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT).encode(this)

    companion object {
        private const val ENVELOPE_VERSION = 17
        private const val ENVELOPE_LABEL = "dilar.response.ecies.v$ENVELOPE_VERSION"
        private const val ASSETS_LABEL = "dilar.media.payload.v1"
    }
}
