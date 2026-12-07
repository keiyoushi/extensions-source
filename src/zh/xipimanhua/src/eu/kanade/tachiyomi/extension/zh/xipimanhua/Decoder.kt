package eu.kanade.tachiyomi.extension.zh.xipimanhua

import android.util.Base64
import keiyoushi.utils.parseAs
import java.math.BigInteger

// The site reader's page list decoding (/assets/runtime/chapter-decoder.js on the reader host):
// "qM9" head "Vx" mid "pL0" tail "Z7", with tail = n / 3 and head = (n - tail) / 2 of the n payload chars
internal fun decodeImages(encoded: String): List<String> {
    val body = encoded.removePrefix("qM9").removeSuffix("Z7")
    val tailLength = (body.length - 5) / 3
    val headLength = (body.length - 5 - tailLength) / 2
    val head = body.take(headLength)
    val mid = body.substring(headLength + 2, body.length - 3 - tailLength)
    val tail = body.takeLast(tailLength)
    val base64 = (tail + head + mid).chunked(7)
        .mapIndexed { index, block -> if (index % 2 == 1) block.reversed() else block }
        .joinToString("")
        .map { DECODED_ALPHABET[ENCODED_ALPHABET.indexOf(it)] }
        .joinToString("")
    return decode(base64).parseAs()
}

// The site reader drops one entry of the list before showing the pages; BigInteger like its BigInt maths
internal fun decoyIndex(size: Int, orderId: Long, sid: Long): Int? {
    val key = (sid.toBigInteger() * DECOY_SID_FACTOR).xor(size.toBigInteger() * DECOY_SIZE_FACTOR)
        .mod(size.toBigInteger())
    return orderId.toBigInteger().xor(key).takeIf { it in BigInteger.ZERO..<size.toBigInteger() }?.toInt()
}

internal fun decode(base64: String): String = Base64.decode(base64, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP).decodeToString()

internal fun encode(text: String): String = Base64.encodeToString(text.encodeToByteArray(), Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)

private const val ENCODED_ALPHABET = "_-9876543210abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ"
private const val DECODED_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
private val DECOY_SID_FACTOR = BigInteger.valueOf(0x9E3779B1L)
private val DECOY_SIZE_FACTOR = BigInteger.valueOf(0x85EBCA6BL)
