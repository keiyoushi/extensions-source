package eu.kanade.tachiyomi.multisrc.vinetheme

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Rect
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import java.io.IOException
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.withLock

class SplitImageInterceptor : Interceptor {
    private val cache = object {
        private val MAX_CAPACITY = 8

        private inner class Entry(
            var response: Response? = null,
            val lock: ReentrantReadWriteLock = ReentrantReadWriteLock().apply { writeLock().lock() },
        )

        private val data = object : LinkedHashMap<String, Entry>() {
            override fun removeEldestEntry(
                eldest: MutableMap.MutableEntry<String, Entry>,
            ): Boolean = synchronized(this) {
                if (size > MAX_CAPACITY) {
                    eldest.value.lock.writeLock().withLock {
                        if (size > MAX_CAPACITY) {
                            eldest.value.response?.close()
                            remove(eldest.key)
                        }
                    }
                }
                false
            }
        }

        inline fun <T> withResponse(key: String, defaultValue: () -> Response, block: (response: Response) -> T): T {
            val entry = synchronized(data) { data.getOrElse(key) { Entry() }.apply { lock.readLock().lock() } }

            return try {
                var response = entry.response

                if (response == null) {
                    try {
                        response = defaultValue()
                        entry.response = response
                    } finally {
                        entry.lock.writeLock().unlock()
                    }
                }

                block(response)
            } finally {
                entry.lock.readLock().unlock()
            }
        }
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (!request.url.toString().startsWith(HTTP_URL)) return chain.proceed(request)
        val url = request.url.queryParameter("url")!!

        return cache.withResponse(url, { chain.proceed(request.newBuilder().url(url).build()) }) { response ->
            val bitmap = response.peekBody(Long.MAX_VALUE).byteStream().use(BitmapFactory::decodeStream)
                ?: throw IOException("Failed to decode image")

            val x0 = request.url.queryParameter("x0")!!.toInt()
            val y0 = request.url.queryParameter("y0")!!.toInt()
            val x1 = request.url.queryParameter("x1")!!.toInt()
            val y1 = request.url.queryParameter("y1")!!.toInt()
            val page = Bitmap.createBitmap(x1 - x0, y1 - y0, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(page)
            canvas.drawBitmap(
                bitmap,
                Rect(x0, y0, x1, y1),
                Rect(0, 0, page.width, page.height),
                null,
            )
            bitmap.recycle()

            val buffer = Buffer()
            page.compress(Bitmap.CompressFormat.JPEG, 95, buffer.outputStream())
            page.recycle()
            response.newBuilder()
                .request(request)
                .body(buffer.asResponseBody(JPEG))
                .build()
        }
    }

    companion object {
        private val JPEG = "image/jpeg".toMediaType()
        const val HTTP_URL = "http://127.0.0.1/split"
    }
}
