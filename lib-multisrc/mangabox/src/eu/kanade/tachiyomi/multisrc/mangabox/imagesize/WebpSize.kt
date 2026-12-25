package eu.kanade.tachiyomi.multisrc.mangabox.imagesize

import keiyoushi.utils.readIntLittleEndian
import keiyoushi.utils.readUShortLittleEndian
import okio.BufferedSource

private const val HEADER_SIZE = 30L

const val WEBP_HEADER_RANGE = "bytes=0-${HEADER_SIZE - 1}"

fun BufferedSource.readWebpSize(): ImageSize {
    request(HEADER_SIZE)
    val header = readByteArray(minOf(HEADER_SIZE, buffer.size))
    if (header.decodeToString(0, 4) != "RIFF" || header.decodeToString(8, 15) != "WEBPVP8") throw Exception("Not a WebP image")

    return when (header[15].toInt().toChar()) {
        // Lossy
        ' ' -> ImageSize(header.readUShortLittleEndian(26) and 0x3fff, header.readUShortLittleEndian(28) and 0x3fff)

        // Lossless
        'L' -> {
            val bits = header.readIntLittleEndian(21)
            ImageSize((bits and 0x3fff) + 1, (bits ushr 14 and 0x3fff) + 1)
        }

        // Extended, with two 24-bit numbers
        'X' -> ImageSize((header.readIntLittleEndian(24) and 0xffffff) + 1, (header.readIntLittleEndian(26) ushr 8) + 1)

        else -> throw Exception("Invalid WebP")
    }
}
