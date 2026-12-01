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

        private val data = object : LinkedHashMap<String, Pair<Response?, ReentrantReadWriteLock>>() {
            override fun removeEldestEntry(
                eldest: MutableMap.MutableEntry<String, Pair<Response?, ReentrantReadWriteLock>>,
            ): Boolean = synchronized(this) {
                if (size > MAX_CAPACITY) {
                    eldest.value.second.writeLock().withLock {
                        if (size > MAX_CAPACITY) {
                            eldest.value.first?.close()
                            remove(eldest.key)
                        }
                    }
                }
                false
            }
        }

        inline fun <T> with(key: String, defaultValue: () -> Response, block: (response: Response) -> T): T {
            var (response, lock) = synchronized(data) {
                val entry = data.getOrElse(key) { null to ReentrantReadWriteLock().apply { writeLock().lock() } }
                if (entry.first == null) {
                    entry
                } else {
                    entry.second.readLock().lock()
                    data[key]!!
                }
            }

            if (response == null) {
                try {
                    response = defaultValue()
                    data[key] = response to lock
                    lock.readLock().lock()
                } finally {
                    lock.writeLock().unlock()
                }
            }

            return try {
                block(response)
            } finally {
                lock.readLock().unlock()
            }
        }
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (!request.url.toString().startsWith(HTTP_URL)) return chain.proceed(request)
        val url = request.url.queryParameter("url")!!

        return cache.with(url, {
            chain.proceed(request.newBuilder().url(url).build())
        }) { response ->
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
