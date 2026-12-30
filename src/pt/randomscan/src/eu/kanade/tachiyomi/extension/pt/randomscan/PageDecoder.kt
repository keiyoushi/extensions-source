package eu.kanade.tachiyomi.extension.pt.randomscan

import android.graphics.Bitmap
import android.graphics.Canvas
import keiyoushi.lib.imagedecoder.ImageDecoder
import keiyoushi.utils.aesCtr
import keiyoushi.utils.aesDecryptWithPrependedIv
import keiyoushi.utils.sha256
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import java.io.IOException
import java.util.zip.ZipInputStream
import kotlin.io.encoding.Base64

private val svgImageRegex = Regex("""base64,([0-9a-zA-Z/+=\s]+)""")
private val jpegMediaType = "image/jpeg".toMediaType()

/** Chapter info body: an 8-byte nonce, then AES-CTR. */
internal fun Response.decryptChapterInfo(key: String): Response = aesDecryptWithPrependedIv(8) { nonce ->
    aesCtr(key.sha256(), nonce + ByteArray(8))
}

/** Page body: a 16-byte IV, then an AES-CTR zip of numbered tiles drawn top to bottom. */
internal fun Response.decodePage(key: String): Response {
    val tiles = ZipInputStream(aesDecryptWithPrependedIv(16) { iv -> aesCtr(("6514b4a8" + key).sha256(), iv) }.body.byteStream()).use { zip ->
        generateSequence { zip.nextEntry }
            .mapNotNull { entry ->
                val index = entry.name.substringBefore('.').toIntOrNull() ?: return@mapNotNull null
                val data = zip.readBytes()
                index to ImageDecoder.decode(if (entry.name.endsWith(".s")) data.svgImage() else data)
            }
            .sortedBy { it.first }
            .map { it.second }
            .toList()
    }
    if (tiles.isEmpty()) throw IOException("Nenhuma imagem na página")

    val page = Bitmap.createBitmap(tiles.maxOf { it.width }, tiles.sumOf { it.height }, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(page)
    var top = 0f
    tiles.forEach {
        canvas.drawBitmap(it, 0f, top, null)
        top += it.height
        it.recycle()
    }

    // WebP stops at 16383 px and pages run taller
    val buffer = Buffer()
    page.compress(Bitmap.CompressFormat.JPEG, 90, buffer.outputStream())
    page.recycle()

    return newBuilder().body(buffer.asResponseBody(jpegMediaType)).build()
}

private fun ByteArray.svgImage(): ByteArray {
    val base64 = svgImageRegex.find(decodeToString())?.groupValues?.get(1)
        ?: throw IOException("Imagem SVG sem dados")
    return Base64.Mime.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL).decode(base64)
}
