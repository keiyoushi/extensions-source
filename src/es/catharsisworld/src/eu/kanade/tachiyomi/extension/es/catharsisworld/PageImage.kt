package eu.kanade.tachiyomi.extension.es.catharsisworld

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import eu.kanade.tachiyomi.multisrc.catharsis.READER_CHANGED
import eu.kanade.tachiyomi.multisrc.catharsis.descramble
import eu.kanade.tachiyomi.multisrc.catharsis.tilePlan
import keiyoushi.utils.xor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import okio.buffer
import java.io.IOException

// The XOR'd image ahead of its keys, tiles shuffled
internal fun Response.pageImage(): Response {
    val body = Buffer()
    use { it.body.source().readAll(body) }
    val keys = body.pageKeys() ?: throw IOException(READER_CHANGED)
    val image = Buffer()
    body.copyTo(image, 0, keys.imageSize)
    val bitmap = BitmapFactory.decodeStream(image.xor(keys.xorKey).buffer().inputStream()) ?: throw IOException(READER_CHANGED)
    val page = descramble(bitmap, keys.gutter) { width, height -> tilePlan(scrambleRandom(keys.scrambleKey), width, height) }
    bitmap.recycle()
    val output = Buffer()
    page.compress(Bitmap.CompressFormat.WEBP, 90, output.outputStream())
    page.recycle()
    return newBuilder()
        .body(output.asResponseBody("image/webp".toMediaType(), output.size))
        .build()
}

// Scramble key, XOR byte and tile gutter the reader reads from the end of a page body
internal class PageKeys(val scrambleKey: String, val xorKey: Byte, val gutter: Int, val imageSize: Long)

// "<key>|<xor>|<gutter>" under a one-byte mask, the magic, then the text's length (u16 BE)
internal fun Buffer.pageKeys(): PageKeys? {
    if (size < TRAILER_SIZE) return null
    if ((0 until 4).any { this[size - TRAILER_SIZE + it] != TRAILER_MAGIC[it] }) return null
    val length = (this[size - 2].toInt() and 0xFF shl 8) or (this[size - 1].toInt() and 0xFF)
    val start = size - TRAILER_SIZE - length
    if (start < 0) return null
    val masked = IntArray(length) { this[start + it].toInt() and 0xFF }
    val fields = (0..255).firstNotNullOfOrNull { mask ->
        CharArray(length) { (masked[it] xor mask).toChar() }.concatToString().takeIf(TRAILER_FIELDS::matches)
    }?.split('|') ?: return null
    return PageKeys(fields[0], fields[1].toInt().toByte(), fields[2].toInt(), start)
}

// FNV-1a and a MurmurHash2 mix of the key, seeding a key-shaped 32-bit generator
internal fun scrambleRandom(key: String): () -> Double {
    var a = 0x811C9DC5.toInt()
    var r = 314159269
    for (char in key) {
        val c = char.code
        a = (a xor c) * 16777619
        r = (r xor (c shl 5 or (c ushr 27))) * 1540483477
    }
    var state = a xor (r ushr 16)
    val increment = r xor 0x6D2B79F5 or 1
    val shiftA = 13 + (a ushr 3) % 5
    val shiftB = 6 + (r ushr 5) % 4
    val shiftC = 12 + ((a xor r) ushr 7) % 5
    val p = r ushr 2 and 14 or 1
    val q = a ushr 4 and 126 or 1
    return {
        state += increment
        var m = state
        m = (m xor (m ushr shiftA)) * (m or p)
        m = m xor (m + (m xor (m ushr shiftB)) * (m or q))
        (m xor (m ushr shiftC)).toUInt().toDouble() / 4294967296.0
    }
}

private const val TRAILER_SIZE = 6
private val TRAILER_MAGIC = byteArrayOf(0xCA.toByte(), 0x74, 0x48, 0x53)
private val TRAILER_FIELDS = Regex("""[0-9a-f]+\|\d{1,3}\|\d{1,2}""")
