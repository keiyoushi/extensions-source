package eu.kanade.tachiyomi.util

import android.graphics.Bitmap
import eu.kanade.tachiyomi.annotations.PreviewApi
import java.io.InputStream

/**
 * Decodes images with the app's own image decoder, for formats Android can't decode on every
 * version (AVIF, JPEG XL, HEIF).
 */
@Suppress("Unused")
@PreviewApi(since = "tachiyomix#39")
object ImageDecoder {

    /**
     * Decode an image, or the first frame of an animated one. Blocking; safe to call from
     * several threads.
     *
     * On an app without it, it throws [java.io.IOException].
     *
     * @param stream the encoded image, read to the end. The caller closes it.
     * @return a new sRGB [Bitmap.Config.ARGB_8888] bitmap, recycled by the caller.
     * @throws java.io.IOException if the image can't be decoded.
     */
    @PreviewApi(since = "tachiyomix#39")
    fun decode(stream: InputStream): Bitmap = throw Exception("Stub!")
}
