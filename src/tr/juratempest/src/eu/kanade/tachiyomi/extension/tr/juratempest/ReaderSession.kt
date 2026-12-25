package eu.kanade.tachiyomi.extension.tr.juratempest

import keiyoushi.lib.ece.Ece
import keiyoushi.utils.aesDecrypt
import keiyoushi.utils.aesGcm
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.Response
import java.security.KeyPairGenerator
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import javax.crypto.KeyAgreement
import kotlin.io.encoding.Base64

class ReaderSession(
    private val readerPass: String,
    private val key: ByteArray,
    imageUrls: List<String>,
) {
    private val renewedUrls = imageUrls.map { it.toHttpUrl() }.associateBy { it.encodedPath }

    fun sign(request: Request): Request {
        val url = (renewedUrls[request.url.encodedPath] ?: request.url).newBuilder()
            .addQueryParameter("rp", readerPass)
            .build()
        return request.newBuilder().url(url).build()
    }

    // "MRE1", a content type byte, the IV, then the image
    fun decrypt(response: Response): Response {
        if (!response.isSuccessful) return response

        val source = response.body.source()
        val header = source.readByteArray(5)
        val cipher = aesGcm(key, source.readByteArray(12)).apply { updateAAD(header) }
        return response.aesDecrypt(cipher)
    }
}

class KeyExchange {
    private val keyPair = KeyPairGenerator.getInstance("EC")
        .apply { initialize(ECGenParameterSpec("secp256r1")) }
        .generateKeyPair()

    val publicKey: String = Base64.encode(Ece.publicKeyToRaw(keyPair.public as ECPublicKey))

    fun unwrap(dto: ChapterKeyDto): ByteArray {
        val shared = KeyAgreement.getInstance("ECDH").run {
            init(keyPair.private)
            doPhase(Ece.rawToPublicKey(dto.serverPublicKey.decodeBase64()), true)
            generateSecret()
        }
        val wrappingKey = Ece.hkdf(shared, salt = ByteArray(0), info = HKDF_INFO, length = 32)
        return dto.wrappedKey.decodeBase64().aesDecrypt(aesGcm(wrappingKey, dto.iv.decodeBase64()))
    }

    private fun String.decodeBase64() = Base64.Mime.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL).decode(this)

    companion object {
        private val HKDF_INFO = "manga-reader chapter key v1".encodeToByteArray()
    }
}
