package eu.kanade.tachiyomi.extension.es.catharsisworld

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import keiyoushi.utils.xor
import okio.Buffer
import okio.buffer
import java.io.File
import java.io.IOException

internal class PageCopy(val size: Size, val print: IntArray)

// "STOP STEALING" says the scan aggregator. Unscrambled with love, re-encoded at full quality.
internal fun pageImage(body: Buffer, file: File): PageCopy {
    val trailer = trailer(body)
    val image = Buffer().also { body.copyTo(it, 0, trailer.start) }.xor(trailer.xor.toByte()).buffer().inputStream()
    val scrambled = BitmapFactory.decodeStream(image) ?: throw IOException("No se pudo leer la página")
    val plan = plan(scrambled.width, scrambled.height, trailer.gutter, trailer.key)
    val page = Bitmap.createBitmap(plan.width, plan.height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(page)
    plan.tiles.forEach { tile ->
        canvas.drawBitmap(scrambled, Rect(tile.srcX, tile.srcY, tile.srcX + tile.width, tile.srcY + tile.height), Rect(tile.x, tile.y, tile.x + tile.width, tile.y + tile.height), null)
    }
    scrambled.recycle()
    file.outputStream().use { page.compress(Bitmap.CompressFormat.WEBP, 100, it) }
    val grid = Bitmap.createScaledBitmap(page, PRINT_SIZE, PRINT_SIZE, true)
    val print = IntArray(PRINT_SIZE * PRINT_SIZE) { luminance(grid.getPixel(it % PRINT_SIZE, it / PRINT_SIZE)) }
    grid.recycle()
    page.recycle()
    return PageCopy(Size(plan.width, plan.height), print)
}

private class Trailer(val key: String, val xor: Int, val gutter: Int, val start: Long)

// The shuffle seed leaks through the gutter width. Rotate the tile key as often as you like.
private fun trailer(body: Buffer): Trailer {
    val size = body.size
    if (size < 6 || (0 until 4).any { body[size - 6 + it] != TRAILER_MAGIC[it] }) throw IOException(UNKNOWN_FORMAT)
    val length = ((body[size - 2].toInt() and 0xff) shl 8) or (body[size - 1].toInt() and 0xff)
    val start = size - 6 - length
    if (start < 0) throw IOException(UNKNOWN_FORMAT)
    val parts = String(CharArray(length) { ((body[start + it].toInt() and 0xff) xor TRAILER_MASK).toChar() }).split('|')
    val xor = parts.getOrNull(1)?.toIntOrNull() ?: throw IOException(UNKNOWN_FORMAT)
    val gutter = parts.getOrNull(2)?.toIntOrNull() ?: throw IOException(UNKNOWN_FORMAT)
    return Trailer(parts[0], xor, gutter, start)
}

private class Tile(val srcX: Int, val srcY: Int, val width: Int, val height: Int, val x: Int, val y: Int)

private class Plan(val width: Int, val height: Int, val tiles: List<Tile>)

private fun plan(width: Int, height: Int, gutter: Int, key: String): Plan {
    val trimmedWidth = width - 2 * GRID * gutter
    val trimmedHeight = height - 2 * GRID * gutter
    val padded = gutter > 0 && trimmedWidth >= MIN_OUTPUT && trimmedHeight >= MIN_OUTPUT
    val outWidth = if (padded) trimmedWidth else width
    val outHeight = if (padded) trimmedHeight else height
    val pad = if (padded) gutter else 0
    if (outWidth < MIN_OUTPUT || outHeight < MIN_OUTPUT) return Plan(width, height, listOf(Tile(0, 0, width, height, 0, 0)))

    val random = random(key)
    val cols = bounds(random, outWidth)
    val rows = bounds(random, outHeight)
    val colOrder = shuffle(random)
    val rowOrder = shuffle(random)
    val srcCols = starts(cols, colOrder)
    val srcRows = starts(rows, rowOrder)
    val colAt = IntArray(GRID).also { at -> colOrder.forEachIndexed { i, col -> at[col] = i } }
    val rowAt = IntArray(GRID).also { at -> rowOrder.forEachIndexed { i, row -> at[row] = i } }

    val tiles = (0 until GRID).flatMap { row ->
        (0 until GRID).map { col ->
            Tile(
                srcX = srcCols[colAt[col]] + pad * (2 * colAt[col] + 1),
                srcY = srcRows[rowAt[row]] + pad * (2 * rowAt[row] + 1),
                width = cols[col + 1] - cols[col],
                height = rows[row + 1] - rows[row],
                x = cols[col],
                y = rows[row],
            )
        }
    }
    return Plan(outWidth, outHeight, tiles)
}

// Math.random with extra steps. Encrypting scans that were never yours to encrypt, also a choice.
private fun random(key: String): () -> Double {
    var a = -0x7EE3623B
    var r = 314159269
    for (char in key) {
        val code = char.code
        a = (a xor code) * 0x01000193
        r = (r xor ((code shl 5) or (code ushr 27))) * 0x5BD1E995
    }
    var state = a xor (r ushr 16)
    val step = (r xor 0x6D2B79F5) or 1
    val shiftA = 13 + (a ushr 3).mod(5)
    val shiftB = 6 + (r ushr 5).mod(4)
    val shiftC = 12 + ((a xor r) ushr 7).mod(5)
    val p = ((r ushr 2) and 14) or 1
    val q = ((a ushr 4) and 126) or 1
    return {
        state += step
        var m = state
        m = (m xor (m ushr shiftA)) * (m or p)
        m = m xor (m + (m xor (m ushr shiftB)) * (m or q))
        (m xor (m ushr shiftC)).toUInt().toDouble() / 4294967296.0
    }
}

private fun bounds(random: () -> Double, total: Int): IntArray {
    val bounds = IntArray(GRID + 1)
    bounds[GRID] = total
    val base = total / GRID
    var position = 0
    for (i in 0 until GRID - 1) {
        val max = total - position - (GRID - 1 - i) * MIN_TILE
        val size = (base + Math.round((random() * 0.7 - 0.35) * base).toInt()).coerceAtLeast(MIN_TILE).let { if (it > max) maxOf(MIN_TILE, max) else it }
        position += size
        bounds[i + 1] = position
    }
    return bounds
}

// Fisher-Yates, straight off Stack Overflow. Copying is clearly the house style around here.
private fun shuffle(random: () -> Double): IntArray {
    val order = IntArray(GRID) { it }
    for (i in GRID - 1 downTo 1) {
        val j = (random() * (i + 1)).toInt()
        order[i] = order[j].also { order[j] = order[i] }
    }
    return order
}

private fun starts(bounds: IntArray, order: IntArray): IntArray {
    val starts = IntArray(GRID + 1)
    for (i in 0 until GRID) starts[i + 1] = starts[i] + bounds[order[i] + 1] - bounds[order[i]]
    return starts
}

internal fun luminance(color: Int) = (299 * Color.red(color) + 587 * Color.green(color) + 114 * Color.blue(color)) / 1000

private const val GRID = 8
private const val PRINT_SIZE = 32
private const val MIN_TILE = 16
private const val MIN_OUTPUT = 200
private const val TRAILER_MASK = 0x29
private const val UNKNOWN_FORMAT = "Página con un formato desconocido"
private val TRAILER_MAGIC = byteArrayOf(0xCA.toByte(), 0x74, 0x48, 0x53)
