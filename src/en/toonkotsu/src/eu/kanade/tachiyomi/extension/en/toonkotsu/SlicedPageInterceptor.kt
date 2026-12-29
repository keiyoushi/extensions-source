package eu.kanade.tachiyomi.extension.en.toonkotsu

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import keiyoushi.lib.imagedecoder.ImageDecoder
import keiyoushi.utils.asJsoup
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser
import java.io.IOException
import kotlin.io.encoding.Base64

// Tall pages come as an SVG of stacked image slices
class SlicedPageInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val response = chain.proceed(chain.request())
        if (response.body.contentType()?.subtype != "svg+xml" || chain.request().url.pathSegments.getOrNull(1) != "page") return response

        val image = try {
            stitch(response.asJsoup(Parser.xmlParser()))
        } catch (e: Exception) {
            throw IOException("Couldn't read this page", e)
        }
        return response.newBuilder().body(image.asResponseBody(JPEG)).build()
    }

    private fun stitch(document: Document): Buffer {
        val svg = document.selectFirst("svg")!!
        val bitmap = Bitmap.createBitmap(svg.intAttr("width"), svg.intAttr("height"), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        val copies = svg.getElementsByTag("use").groupBy { it.attr("href").removePrefix("#") }

        fun Element.drawAt(slice: Bitmap, offsetY: Float) {
            val x = floatAttr("x")
            val y = floatAttr("y") + offsetY
            canvas.drawBitmap(slice, null, RectF(x, y, x + floatAttr("width"), y + floatAttr("height")), paint)
        }

        // A slice covers its own shifted copies, which only show in the gaps between slices
        svg.getElementsByTag("image").forEach { image ->
            val slice = ImageDecoder.decode(Base64.Mime.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL).decode(image.attr("href").substringAfter("base64,")))
            copies[image.id()].orEmpty().forEach { image.drawAt(slice, it.floatAttr("y")) }
            image.drawAt(slice, 0f)
            slice.recycle()
        }

        val buffer = Buffer()
        val encoded = bitmap.compress(Bitmap.CompressFormat.JPEG, 95, buffer.outputStream())
        bitmap.recycle()
        if (!encoded) throw IOException("Couldn't encode this page")
        return buffer
    }

    private fun Element.intAttr(name: String) = attr(name).toFloat().toInt()

    private fun Element.floatAttr(name: String) = attr(name).toFloat()

    companion object {
        private val JPEG = "image/jpeg".toMediaType()
    }
}
