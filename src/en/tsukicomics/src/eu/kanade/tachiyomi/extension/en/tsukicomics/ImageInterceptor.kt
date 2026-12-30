package eu.kanade.tachiyomi.extension.en.tsukicomics

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Rect
import keiyoushi.source.model.Page
import keiyoushi.utils.parseAs
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

class ImageInterceptor(private val fetchPages: suspend (String, String) -> List<Page>) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        var request = chain.request()
        var tiles = request.url.fragment?.parseAs<Tiles>() ?: return chain.proceed(request)
        var response = chain.proceed(request)
        // Image links last 10 minutes; the app keeps them in its page list cache
        if (response.code == 403) {
            response.close()
            val page = refreshedPages(tiles.seriesId, tiles.chapterId)[tiles.index]
            request = request.newBuilder().url(page.imageUrl!!).build()
            tiles = request.url.fragment!!.parseAs<Tiles>()
            response = chain.proceed(request)
        }
        if (!response.isSuccessful) return response

        val image = response.use { BitmapFactory.decodeStream(it.body.byteStream()) }
        val result = arrange(image, tiles)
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

    @Synchronized
    private fun refreshedPages(seriesId: String, chapterId: String): List<Page> {
        refreshed
            ?.takeIf { it.chapterId == chapterId && Clock.System.now() - it.fetchedAt < 8.minutes }
            ?.let { return it.pages }
        val fetchedAt = Clock.System.now()
        val pages = runBlocking { fetchPages(seriesId, chapterId) }
        refreshed = RefreshedPages(chapterId, fetchedAt, pages)
        return pages
    }

    private class RefreshedPages(val chapterId: String, val fetchedAt: Instant, val pages: List<Page>)

    private fun arrange(image: Bitmap, tiles: Tiles): Bitmap {
        val result = Bitmap.createBitmap(tiles.width, tiles.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        val cell = tiles.size + 2 * tiles.padding

        tiles.order.forEachIndexed { index, position ->
            val source = tileRect(index, tiles.columns, cell).apply { inset(tiles.padding, tiles.padding) }
            canvas.drawBitmap(image, source, tileRect(position, tiles.columns, tiles.size), null)
        }
        return result
    }

    private fun tileRect(index: Int, columns: Int, size: Int): Rect {
        val left = index % columns * size
        val top = index / columns * size
        return Rect(left, top, left + size, top + size)
    }

    companion object {
        private val MEDIA_TYPE = "image/jpeg".toMediaType()
    }
}
