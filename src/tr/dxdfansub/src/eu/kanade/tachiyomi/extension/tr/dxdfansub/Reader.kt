package eu.kanade.tachiyomi.extension.tr.dxdfansub

import keiyoushi.lib.aessiv.ChaCha20Poly1305
import keiyoushi.lib.ece.Ece
import keiyoushi.utils.aesDecrypt
import keiyoushi.utils.aesGcm
import keiyoushi.utils.decodeHex
import keiyoushi.utils.hmacSha256
import keiyoushi.utils.sha256
import keiyoushi.utils.xor
import okhttp3.Interceptor
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import java.io.IOException
import java.security.KeyPairGenerator
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import javax.crypto.KeyAgreement

class ReaderKey {
    private val keyPair = KeyPairGenerator.getInstance("EC").run {
        initialize(ECGenParameterSpec("secp256r1"))
        generateKeyPair()
    }

    val publicKey: String = Base64.getUrlEncoder().withoutPadding().encodeToString(Ece.publicKeyToRaw(keyPair.public as ECPublicKey))

    @OptIn(ExperimentalStdlibApi::class)
    fun unwrap(serverKey: String, wrappedKey: String, iv: String): String {
        val secret = KeyAgreement.getInstance("ECDH").run {
            init(keyPair.private)
            doPhase(Ece.rawToPublicKey(serverKey.decodeBase64()), true)
            generateSecret()
        }
        val wrappingKey = Ece.hkdf(secret, ByteArray(0), "asura-reader-wk-v1".encodeToByteArray(), 32)
        val key = wrappedKey.decodeBase64().aesDecrypt(aesGcm(wrappingKey, iv.decodeBase64()))
        return "asura-ck-v1".hmacSha256(key.xor("asura-mask-v1".sha256())).toHexString()
    }
}

class PageInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val key = request.url.fragment?.decodeHex() ?: return chain.proceed(request)
        val response = chain.proceed(request)
        if (!response.isSuccessful) return response

        val file = response.body.bytes()
        val image = try {
            ChaCha20Poly1305.decrypt(key, file.copyOf(12), file.copyOfRange(12, file.size), ByteArray(0))
        } catch (e: IllegalArgumentException) {
            throw IOException("Could not decode the page", e)
        }
        return response.newBuilder().body(image.toResponseBody(response.body.contentType())).build()
    }
}

internal fun openManifest(sealed: String, nonce: String): String {
    val data = sealed.decodeBase64()
    val seed = nonce.decodeBase64()
    val key = seed.hmacSha256(MANIFEST_KEY.decodeHex())
    val stream = Buffer()
    var block = 0
    while (stream.size < data.size) stream.write(Buffer().write(seed).writeInt(block++).readByteArray().hmacSha256(key))
    return data.xor(stream.readByteArray()).decodeToString()
}

private fun String.decodeBase64(): ByteArray = Base64.getUrlDecoder().decode(this)

private const val MANIFEST_KEY = "36f3217f74b0331e2c0cae4423eb27e0ec5a8f04e2a50ecdc4b2a3a507bea2af"
