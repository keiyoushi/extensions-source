@file:Suppress("ktlint:standard:package-name")

package eu.kanade.tachiyomi.extension.id.Luvyaa

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Rect
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import java.io.IOException
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes

// The url fragment is "<chapter id>/<page number>/<scramble data>"
class ImageInterceptor(private val getImageUrls: suspend (chapterId: String) -> List<HttpUrl>) : Interceptor {

    private var refreshed: RefreshedChapter? = null

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val (chapterId, pageNumber) = request.url.fragment?.split("/") ?: return chain.proceed(request)
        val response = chain.proceed(request)
        return try {
            if (response.code == 403) {
                // Image links expire after a few hours, while the app keeps them in its page list cache
                response.close()
                val url = freshUrls(chapterId).firstOrNull { it.fragment!!.startsWith("$chapterId/$pageNumber/") }
                    ?: throw IOException("Halaman tidak tersedia")
                chain.proceed(request.newBuilder().url(url).build()).unscramble(url)
            } else {
                response.unscramble(request.url)
            }
        } catch (e: Exception) {
            response.close()
            throw e as? IOException ?: IOException(e.message, e)
        }
    }

    // Pages loading at the same time share the new links
    @Synchronized
    private fun freshUrls(chapterId: String): List<HttpUrl> {
        refreshed?.takeIf { it.id == chapterId && Clock.System.now() - it.fetchedAt < 5.minutes }?.let { return it.urls }
        return runBlocking { getImageUrls(chapterId) }.also { refreshed = RefreshedChapter(chapterId, it) }
    }

    private fun Response.unscramble(url: HttpUrl): Response {
        val (chapterId, pageNumber, scrambleData) = url.fragment!!.split("/")
        if (!isSuccessful || scrambleData.isEmpty()) return this
        val scramble = decryptScramble(scrambleData, chapterId, pageNumber.toInt())
        val source = use { BitmapFactory.decodeStream(it.body.byteStream()) } ?: throw IOException("Gagal membaca gambar")
        val output = source.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(output)
        // The right and bottom edges left over by the tiles stay in place
        val width = if (scramble.columns == 1) source.width else source.width / scramble.columns / 8 * 8
        val height = source.height / scramble.rows / 8 * 8
        scramble.positions().forEachIndexed { from, to ->
            canvas.drawBitmap(source, tile(from, scramble.columns, width, height), tile(to, scramble.columns, width, height), null)
        }
        val buffer = Buffer().apply { output.compress(Bitmap.CompressFormat.JPEG, 95, outputStream()) }
        source.recycle()
        output.recycle()
        return newBuilder().body(buffer.asResponseBody("image/jpeg".toMediaType())).build()
    }

    private fun tile(index: Int, columns: Int, width: Int, height: Int): Rect {
        val x = index % columns * width
        val y = index / columns * height
        return Rect(x, y, x + width, y + height)
    }

    private class RefreshedChapter(val id: String, val urls: List<HttpUrl>) {
        val fetchedAt = Clock.System.now()
    }
}
