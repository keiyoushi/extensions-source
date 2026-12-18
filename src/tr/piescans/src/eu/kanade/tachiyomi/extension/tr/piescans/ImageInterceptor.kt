package eu.kanade.tachiyomi.extension.tr.piescans

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Rect
import keiyoushi.utils.parseAs
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import java.io.IOException

// Scrambled pages are redrawn as the site's reader does: tile i of the file goes to position tiles[i]
class ImageInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val scramble = request.url.fragment?.parseAs<ScrambleDto>() ?: return chain.proceed(request)
        val response = chain.proceed(request)
        if (!response.isSuccessful) return response
        val source = response.use { BitmapFactory.decodeStream(it.body.byteStream()) }
            ?: throw IOException("Failed to decode image")
        val output = source.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(output)
        val tileWidth = scramble.tileWidth
        val tileHeight = scramble.tileHeight
        scramble.tiles.forEachIndexed { from, to ->
            val sx = from % scramble.cols * tileWidth
            val sy = from / scramble.cols * tileHeight
            val dx = to % scramble.cols * tileWidth
            val dy = to / scramble.cols * tileHeight
            canvas.drawBitmap(source, Rect(sx, sy, sx + tileWidth, sy + tileHeight), Rect(dx, dy, dx + tileWidth, dy + tileHeight), null)
        }
        val buffer = Buffer().apply { output.compress(Bitmap.CompressFormat.JPEG, 95, outputStream()) }
        source.recycle()
        output.recycle()
        return response.newBuilder()
            .body(buffer.asResponseBody("image/jpeg".toMediaType()))
            .build()
    }
}
