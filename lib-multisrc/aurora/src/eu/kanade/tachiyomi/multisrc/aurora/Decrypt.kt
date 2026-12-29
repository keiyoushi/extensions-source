package eu.kanade.tachiyomi.multisrc.aurora

import keiyoushi.utils.hmacSha256
import keiyoushi.utils.readIntBigEndian
import keiyoushi.utils.xorInPlace
import kotlin.io.encoding.Base64

fun decrypt(payload: String, key: String): String {
    val bytes = Base64.UrlSafe.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL).decode(payload)
    val nonce = bytes.copyOfRange(5, 13)
    val cipherText = bytes.copyOfRange(13, bytes.size)
    val chapterKey = Base64.Mime.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL).decode(key)

    val keystream = (0..cipherText.size / 32).fold(ByteArray(0)) { stream, block ->
        stream + (nonce + block.toByte()).hmacSha256(chapterKey)
    }
    return cipherText.xorInPlace(keystream).decodeToString()
}

fun getParams(value: String): Pair<Int, Int> {
    val bytes = Base64.UrlSafe.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL).decode(value)
    return bytes.first().toInt() to bytes.readIntBigEndian(1)
}
