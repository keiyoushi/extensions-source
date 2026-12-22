package eu.kanade.tachiyomi.extension.ja.mangarawai

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Rect
import keiyoushi.source.model.Page
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

class ImageInterceptor(private val fetchPages: suspend (Int, Double) -> List<Page>) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val (mangaId, chapterNumber, index, tiles) = request.url.fragment?.split("|") ?: return chain.proceed(request)
        var response = chain.proceed(request)
        // Image links answer an empty 200 after 30 minutes; the app keeps them in its page list cache
        if (response.body.contentLength() == 0L) {
            response.close()
            val page = refreshedPages(mangaId.toInt(), chapterNumber.toDouble())[index.toInt()]
            response = chain.proceed(request.newBuilder().url(page.imageUrl!!).build())
        }
        if (tiles.isEmpty() || !response.isSuccessful) return response

        val image = response.use { BitmapFactory.decodeStream(it.body.byteStream()) }
        val result = arrange(image, tiles.split(",").map { it.toInt() })
        image.recycle()

        val buffer = Buffer()
        result.compress(Bitmap.CompressFormat.JPEG, 90, buffer.outputStream())
        result.recycle()

        return response.newBuilder()
            .body(buffer.asResponseBody(MEDIA_TYPE, buffer.size))
            .build()
    }

    // Last refreshed chapter, so its other expired pages need no further request
    private var refreshed: RefreshedPages? = null

    // A refreshed list is reused for 20 of the 30 minutes its links last
    @Synchronized
    private fun refreshedPages(mangaId: Int, chapterNumber: Double): List<Page> {
        refreshed
            ?.takeIf { it.mangaId == mangaId && it.chapterNumber == chapterNumber && Clock.System.now() - it.fetchedAt < 20.minutes }
            ?.let { return it.pages }
        val fetchedAt = Clock.System.now()
        val pages = runBlocking { fetchPages(mangaId, chapterNumber) }
        refreshed = RefreshedPages(mangaId, chapterNumber, fetchedAt, pages)
        return pages
    }

    private class RefreshedPages(val mangaId: Int, val chapterNumber: Double, val fetchedAt: Instant, val pages: List<Page>)

    private fun arrange(image: Bitmap, tiles: List<Int>): Bitmap {
        val result = Bitmap.createBitmap(image.width, image.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        val width = image.width / GRID_SIZE
        val height = image.height / GRID_SIZE

        tiles.forEachIndexed { index, tile ->
            canvas.drawBitmap(image, tileRect(tile, width, height), tileRect(index, width, height), null)
        }
        return result
    }

    private fun tileRect(index: Int, width: Int, height: Int): Rect {
        val left = index % GRID_SIZE * width
        val top = index / GRID_SIZE * height
        return Rect(left, top, left + width, top + height)
    }

    companion object {
        private const val GRID_SIZE = 4
        private val MEDIA_TYPE = "image/jpeg".toMediaType()
    }
}
