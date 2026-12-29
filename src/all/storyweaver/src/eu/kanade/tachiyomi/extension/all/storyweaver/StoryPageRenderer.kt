package eu.kanade.tachiyomi.extension.all.storyweaver

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import okio.Buffer

/**
 * Composites a StoryWeaver page illustration with its extracted story text onto a single JPEG.
 * Uses [StaticLayout] so Android's HarfBuzz shaper handles Indic scripts and RTL languages natively.
 */
object StoryPageRenderer {
    private const val PAGE_WIDTH = 1080
    private const val PADDING_H = 56
    private const val PADDING_V = 48
    private const val TEXT_SIZE_STORY = 42f
    private const val TEXT_SIZE_COVER = 54f
    private const val LINE_SPACING_MULT = 1.25f

    fun render(
        imageBytes: ByteArray?,
        text: String,
        isCover: Boolean,
        isRtl: Boolean,
    ): ByteArray {
        val illustration = imageBytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
        val scaledHeight = if (illustration != null && illustration.width > 0) {
            (illustration.height.toLong() * PAGE_WIDTH / illustration.width).toInt().coerceAtLeast(1)
        } else {
            0
        }

        val contentWidth = PAGE_WIDTH - (PADDING_H * 2)
        val layout = text.takeIf(String::isNotBlank)?.let { body ->
            val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(28, 28, 30)
                textSize = if (isCover) TEXT_SIZE_COVER else TEXT_SIZE_STORY
                isFakeBoldText = isCover
            }
            val alignment = when {
                isCover -> Layout.Alignment.ALIGN_CENTER
                isRtl -> Layout.Alignment.ALIGN_OPPOSITE
                else -> Layout.Alignment.ALIGN_NORMAL
            }
            StaticLayout.Builder.obtain(body, 0, body.length, paint, contentWidth)
                .setAlignment(alignment)
                .setLineSpacing(0f, LINE_SPACING_MULT)
                .setIncludePad(true)
                .build()
        }

        val textBlockHeight = if (layout != null) layout.height + (PADDING_V * 2) else 0
        val totalHeight = (scaledHeight + textBlockHeight).coerceAtLeast(400)

        val bitmap = Bitmap.createBitmap(PAGE_WIDTH, totalHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)

        if (illustration != null) {
            val dest = Rect(0, 0, PAGE_WIDTH, scaledHeight)
            canvas.drawBitmap(illustration, null, dest, Paint(Paint.FILTER_BITMAP_FLAG))
            illustration.recycle()
        }

        if (layout != null) {
            val textTop = if (scaledHeight > 0) {
                scaledHeight + PADDING_V
            } else {
                ((totalHeight - layout.height) / 2).coerceAtLeast(PADDING_V)
            }
            canvas.save()
            canvas.translate(PADDING_H.toFloat(), textTop.toFloat())
            layout.draw(canvas)
            canvas.restore()
        }

        return Buffer().use { buf ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 88, buf.outputStream())
            bitmap.recycle()
            buf.readByteArray()
        }
    }
}
