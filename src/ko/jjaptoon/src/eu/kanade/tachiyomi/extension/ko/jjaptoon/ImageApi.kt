package eu.kanade.tachiyomi.extension.ko.jjaptoon

import android.annotation.SuppressLint
import keiyoushi.utils.aesCbc
import keiyoushi.utils.aesDecrypt
import keiyoushi.utils.aesEncrypt
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonRequestBody
import keiyoushi.utils.toJsonString
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.RequestBody
import org.jsoup.nodes.Document
import java.security.KeyFactory
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import kotlin.io.encoding.Base64

// Built from the settings that every page of the site holds
class ImageApi(document: Document) {

    private val config = document.selectFirst("script:containsData(picUrl)")!!.data()

    val imageUrl: HttpUrl = config("picUrl").toHttpUrl()

    val headers: Headers = Headers.headersOf("os", "pc", "sign", sign(config("pubkey").decodeBase64()))

    private val key = config("aesKey").decodeBase64()
    private val iv = config("aesIv").decodeBase64()

    private fun config(name: String) = config.substringAfter("$name:\"").substringBefore('"')

    @SuppressLint("KeiManualCrypto")
    private fun sign(publicKey: ByteArray): String {
        val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding").apply {
            init(Cipher.ENCRYPT_MODE, KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(publicKey)))
        }
        return cipher.doFinal("cartoon".encodeToByteArray()).encodeBase64()
    }

    fun requestBody(path: String): RequestBody {
        val value = listOf(path).toJsonString().encodeToByteArray().aesEncrypt(aesCbc(key, iv, encrypt = true))
        return EncryptedDto(value.encodeBase64()).toJsonRequestBody()
    }

    fun decrypt(data: String): String = data.decodeBase64().aesDecrypt(aesCbc(key, iv)).decodeToString()
        .parseAs<SignedUrlsDto>().data.first()

    private fun String.decodeBase64() = Base64.Mime.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL).decode(this)

    private fun ByteArray.encodeBase64() = Base64.encode(this)
}
