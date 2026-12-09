package eu.kanade.tachiyomi.extension.ru.rutoki

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import keiyoushi.utils.applicationContext
import keiyoushi.utils.parseAs
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import java.io.File
import java.io.IOException

/** Draws the reader's text layer, carried in the page url's fragment, onto the page image */
class TextLayerInterceptor(private val fontUrl: () -> String, private val sourceId: Long) : Interceptor {

    @Volatile
    private var typeface: Typeface? = null

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val fragment = request.url.fragment ?: return chain.proceed(request)
        val typeface = loadFont(chain)
        val response = chain.proceed(request)
        if (!response.isSuccessful) return response

        val options = BitmapFactory.Options().apply { inMutable = true }
        val page = response.use { BitmapFactory.decodeStream(it.body.byteStream(), null, options) }
            ?: throw IOException("Не удалось открыть изображение")
        val canvas = Canvas(page)
        fragment.parseAs<List<TextArea>>().forEach { it.draw(canvas, typeface, page.width, page.height) }

        val image = Buffer()
        val encoded = page.compress(Bitmap.CompressFormat.JPEG, 90, image.outputStream())
        page.recycle()
        if (!encoded) throw IOException("Не удалось сохранить изображение")
        return response.newBuilder()
            .body(image.asResponseBody(JPEG, image.size))
            .build()
    }

    private fun TextArea.draw(canvas: Canvas, typeface: Typeface, width: Int, height: Int) {
        val left = bounds[0].coerceIn(0, width).toFloat()
        val top = bounds[1].coerceIn(0, height).toFloat()
        val centerX = (left + bounds[2].coerceIn(0, width)) / 2
        val centerY = (top + bounds[3].coerceIn(0, height)) / 2

        blocks.forEach { block ->
            val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.typeface = typeface
                textSize = block.fontSize
                color = if (block.color == WHITE) Color.WHITE else Color.BLACK
            }
            val outline = Paint(fill).apply {
                style = Paint.Style.STROKE
                strokeWidth = OUTLINE_WIDTH
                strokeJoin = Paint.Join.ROUND
                color = if (block.color == WHITE) Color.BLACK else Color.WHITE
            }
            // Lines are anchored at the top of the em box, as canvas textBaseline "top"
            val metrics = fill.fontMetrics
            val baseline = -metrics.ascent / (metrics.descent - metrics.ascent) * block.fontSize

            canvas.save()
            canvas.rotate(block.angle, centerX, centerY)
            block.lines.forEach { line ->
                val text = line.text.clean()
                val x = left + line.position[0]
                val y = top + line.position[1] + baseline
                canvas.drawText(text, x, y, outline)
                canvas.drawText(text, x, y, fill)
            }
            canvas.restore()
        }
    }

    /** The site reader's own cleanup of the text it draws */
    private fun String.clean(): String {
        var text = this
        if ('(' !in text) text = text.replace(")", "")
        if (')' !in text) text = text.replace("(", "")
        return text.replace("é", "e").replace(":.", ".").replace(":!", "!").replace(":?", "!?")
    }

    @Synchronized
    private fun loadFont(chain: Interceptor.Chain): Typeface {
        typeface?.let { return it }
        val file = applicationContext.cacheDir.resolve("source_$sourceId/Font.ttf")
        if (!file.exists()) {
            val request = chain.request().newBuilder().url(fontUrl()).build()
            chain.proceed(request).use { response ->
                if (!response.isSuccessful) throw IOException("Не удалось загрузить шрифт сайта (HTTP ${response.code})")
                file.parentFile!!.mkdirs()
                val part = File(file.parentFile, "${file.name}.part")
                part.outputStream().use { response.body.byteStream().copyTo(it) }
                part.renameTo(file)
            }
        }
        return Typeface.createFromFile(file).also { typeface = it }
    }
}

private val JPEG = "image/jpeg".toMediaType()

// Boxes without a colour are drawn in the canvas default, black
private const val WHITE = "white"

// The reader strokes with lineWidth 8 on a canvas drawn at twice the text size
private const val OUTLINE_WIDTH = 4f
