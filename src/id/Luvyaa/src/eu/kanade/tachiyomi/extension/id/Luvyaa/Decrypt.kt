@file:Suppress("ktlint:standard:package-name")

package eu.kanade.tachiyomi.extension.id.Luvyaa

import keiyoushi.utils.readIntBigEndian
import kotlin.io.encoding.Base64

fun decryptUrl(payload: String, chapterId: String, pageNumber: Int): String {
    val bytes = decrypt(payload, "$chapterId:$pageNumber:lvu1")
    check(bytes.first() == 1.toByte()) { "Format halaman tidak dikenal" }
    return bytes.decodeToString(1, bytes.size - 1)
}

fun decryptScramble(payload: String, chapterId: String, pageNumber: Int): Scramble {
    val bytes = decrypt(payload, "$chapterId:$pageNumber:lv3k")
    val version = bytes[0].toInt()
    check(version in 1..3) { "Format halaman tidak dikenal" }
    return if (version == 1) {
        Scramble(version, columns = 1, rows = bytes[1].toInt(), seed = bytes.readIntBigEndian(4))
    } else {
        Scramble(version, columns = bytes[1].toInt(), rows = bytes[2].toInt(), seed = bytes.readIntBigEndian(4))
    }
}

private fun decrypt(payload: String, key: String): ByteArray {
    var state = key.fold(0x811C9DC5.toInt()) { hash, char -> (hash xor char.code) * 0x01000193 }
    val bytes = Base64.UrlSafe.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL).decode(payload)
    return ByteArray(bytes.size) {
        state += GOLDEN_RATIO
        (bytes[it].toInt() xor mix(state)).toByte()
    }
}

class Scramble(private val version: Int, val columns: Int, val rows: Int, private val seed: Int) {

    /** The position of each tile of the file in the page. */
    fun positions(): IntArray {
        val positions = IntArray(columns * rows) { it }
        var state = seed
        for (last in positions.lastIndex downTo 1) {
            val other = if (version == 3) {
                state += GOLDEN_RATIO
                (mix(state).toUInt() % (last + 1).toUInt()).toInt()
            } else {
                state += 0x6D2B79F5
                (mulberry(state).toUInt().toLong() * (last + 1) ushr 32).toInt()
            }
            positions.swap(last, other)
        }
        if (positions.indices.all { positions[it] == it }) positions.swap(0, 1)
        return positions
    }

    private fun IntArray.swap(a: Int, b: Int) {
        this[a] = this[b].also { this[b] = this[a] }
    }

    private fun mulberry(state: Int): Int {
        var value = (state xor (state ushr 15)) * (state or 1)
        value = value xor (value + (value xor (value ushr 7)) * (value or 61))
        return value xor (value ushr 14)
    }
}

private fun mix(state: Int): Int {
    var value = (state xor (state ushr 16)) * 0x85EBCA6B.toInt()
    value = (value xor (value ushr 13)) * 0xC2B2AE35.toInt()
    return value xor (value ushr 16)
}

private const val GOLDEN_RATIO = 0x9E3779B9.toInt()
