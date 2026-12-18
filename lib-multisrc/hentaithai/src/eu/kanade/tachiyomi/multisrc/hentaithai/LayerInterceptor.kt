package eu.kanade.tachiyomi.multisrc.hentaithai

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import java.io.IOException

/** Draws the transparent text layer (url in the fragment) over the clean page, as the site's reader stacks them. */
class LayerInterceptor : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val layerUrl = request.url.fragment?.toHttpUrlOrNull() ?: return chain.proceed(request)

        val response = chain.proceed(request)
        if (!response.isSuccessful) return response

        val page = response.use {
            BitmapFactory.decodeStream(it.body.byteStream(), null, BitmapFactory.Options().apply { inMutable = true })
        } ?: throw IOException("โหลดหน้านี้ไม่สำเร็จ ลองโหลดใหม่อีกครั้ง")

        val buffer = Buffer()
        try {
            val layerResponse = chain.proceed(request.newBuilder().url(layerUrl).build())
            if (!layerResponse.isSuccessful) return layerResponse
            val layer = layerResponse.use { BitmapFactory.decodeStream(it.body.byteStream()) }
                ?: throw IOException("โหลดข้อความของหน้านี้ไม่สำเร็จ ลองโหลดใหม่อีกครั้ง")
            try {
                Canvas(page).drawBitmap(layer, null, Rect(0, 0, page.width, page.height), Paint(Paint.FILTER_BITMAP_FLAG))
            } finally {
                layer.recycle()
            }
            if (!page.compress(WEBP_FORMAT, 90, buffer.outputStream())) throw IOException("แสดงหน้านี้ไม่สำเร็จ ลองโหลดใหม่อีกครั้ง")
        } finally {
            page.recycle()
        }

        return response.newBuilder()
            .header("Content-Type", WEBP_MEDIA_TYPE.toString())
            .header("Content-Length", buffer.size.toString())
            .body(buffer.asResponseBody(WEBP_MEDIA_TYPE, buffer.size))
            .build()
    }

    companion object {
        private val WEBP_MEDIA_TYPE = "image/webp".toMediaType()

        @Suppress("DEPRECATION")
        private val WEBP_FORMAT = Bitmap.CompressFormat.WEBP
    }
}
