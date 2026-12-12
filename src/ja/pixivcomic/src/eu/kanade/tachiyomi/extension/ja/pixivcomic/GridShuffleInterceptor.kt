package eu.kanade.tachiyomi.extension.ja.pixivcomic

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Rect
import keiyoushi.utils.readIntLittleEndian
import keiyoushi.utils.sha256
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import java.io.IOException

class GridShuffleInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val shuffle = parseFragment(request.url) ?: return chain.proceed(request)
        val response = chain.proceed(request)
        if (!response.isSuccessful) return response

        val image = response.use { BitmapFactory.decodeStream(it.body.byteStream()) }
            ?: throw IOException("画像を読み込めませんでした。再試行してください。")
        val result = unshuffle(image, shuffle)
        image.recycle()

        val buffer = Buffer()
        result.compress(Bitmap.CompressFormat.JPEG, 95, buffer.outputStream())
        result.recycle()
        return response.newBuilder()
            .body(buffer.asResponseBody("image/jpeg".toMediaType(), buffer.size))
            .build()
    }

    private fun unshuffle(image: Bitmap, shuffle: GridShuffle): Bitmap {
        val gridSize = shuffle.gridSize
        val width = image.width
        val height = image.height
        val columns = width / gridSize
        val result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        val src = Rect()
        val dst = Rect()

        val random = Xoshiro128StarStar((shuffle.salt + shuffle.key).sha256())
        repeat(100) { random.next() }

        for (top in 0 until height step gridSize) {
            val bottom = minOf(top + gridSize, height)
            val order = IntArray(columns) { it }
            for (i in columns - 1 downTo 1) {
                val j = Integer.remainderUnsigned(random.next(), i + 1)
                order[i] = order[j].also { order[j] = order[i] }
            }
            order.forEachIndexed { shuffled, original ->
                src.set(shuffled * gridSize, top, (shuffled + 1) * gridSize, bottom)
                dst.set(original * gridSize, top, (original + 1) * gridSize, bottom)
                canvas.drawBitmap(image, src, dst, null)
            }
        }

        val shuffledWidth = columns * gridSize
        if (width > shuffledWidth) {
            src.set(shuffledWidth, 0, width, height)
            canvas.drawBitmap(image, src, src, null)
        }

        return result
    }

    private class Xoshiro128StarStar(seed: ByteArray) {
        private val s = IntArray(4) { seed.readIntLittleEndian(it * 4) }

        fun next(): Int {
            val result = Integer.rotateLeft(s[1] * 5, 7) * 9
            val t = s[1] shl 9
            s[2] = s[2] xor s[0]
            s[3] = s[3] xor s[1]
            s[1] = s[1] xor s[2]
            s[0] = s[0] xor s[3]
            s[2] = s[2] xor t
            s[3] = Integer.rotateLeft(s[3], 11)
            return result
        }
    }

    companion object {
        const val KEY_HEADER = "X-Cobalt-Thumber-Parameter-GridShuffle-Key"

        fun parseFragment(url: HttpUrl): GridShuffle? {
            val parts = url.fragment?.split(":", limit = 3) ?: return null
            if (parts.size != 3) return null
            val gridSize = parts[0].toIntOrNull() ?: return null
            return GridShuffle(gridSize, key = parts[1], salt = parts[2])
        }
    }
}

class GridShuffle(val gridSize: Int, val key: String, val salt: String)
