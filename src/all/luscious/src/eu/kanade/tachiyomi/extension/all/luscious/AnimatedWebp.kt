package eu.kanade.tachiyomi.extension.all.luscious

import android.graphics.Bitmap
import android.media.MediaDataSource
import android.media.MediaMetadataRetriever
import android.os.Build
import androidx.annotation.RequiresApi
import okio.Buffer

@RequiresApi(Build.VERSION_CODES.P)
internal fun videoToAnimatedWebp(video: ByteArray): Buffer {
    val retriever = MediaMetadataRetriever()
    try {
        retriever.setDataSource(ByteArrayDataSource(video))
        val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong()
        val frameCount = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)!!.toInt()

        val frames = Buffer()
        var width = 0
        var height = 0
        // a few frames per call, to bound memory
        for (start in 0 until frameCount step FRAMES_PER_BATCH) {
            retriever.getFramesAtIndex(start, minOf(FRAMES_PER_BATCH, frameCount - start)).forEachIndexed { i, bitmap ->
                val index = start + i
                width = bitmap.width
                height = bitmap.height
                // constant frame rate, rounded so the frames add up to the video's duration
                val duration = (index + 1) * durationMs / frameCount - index * durationMs / frameCount
                frames.writeAnimationFrame(bitmap, duration.toInt())
                bitmap.recycle()
            }
        }

        val canvas = Buffer()
            .writeByte(FLAG_ANIMATION)
            .writeUInt24(0)
            .writeUInt24(width - 1)
            .writeUInt24(height - 1)
        val webp = Buffer()
            .writeUtf8("WEBP")
            .writeChunk("VP8X", canvas)
            // background colour, then loop count 0 = forever
            .writeChunk("ANIM", Buffer().writeIntLe(0).writeShortLe(0))
            .apply { writeAll(frames) }
        return Buffer().writeChunk("RIFF", webp)
    } finally {
        retriever.release()
    }
}

private fun Buffer.writeAnimationFrame(bitmap: Bitmap, durationMs: Int) {
    val image = Buffer().also { bitmap.compress(WEBP_LOSSY, FRAME_QUALITY, it.outputStream()) }
    val frame = Buffer()
        .writeUInt24(0)
        .writeUInt24(0)
        .writeUInt24(bitmap.width - 1)
        .writeUInt24(bitmap.height - 1)
        .writeUInt24(durationMs)
        .writeByte(FLAG_NO_BLEND)
    // the single-frame file's VP8 chunk, after RIFF size WEBP
    image.skip(12)
    while (!image.exhausted()) {
        val fourCc = image.readUtf8(4)
        val size = image.readIntLe().toLong()
        val padded = size + size % 2
        if (fourCc == "VP8 ") {
            frame.writeUtf8(fourCc).writeIntLe(size.toInt())
            frame.write(image, padded)
        } else {
            image.skip(padded)
        }
    }
    writeChunk("ANMF", frame)
}

private fun Buffer.writeChunk(fourCc: String, data: Buffer): Buffer {
    val size = data.size
    writeUtf8(fourCc).writeIntLe(size.toInt()).writeAll(data)
    if (size % 2 == 1L) writeByte(0)
    return this
}

private fun Buffer.writeUInt24(value: Int): Buffer = writeByte(value).writeByte(value shr 8).writeByte(value shr 16)

private class ByteArrayDataSource(private val data: ByteArray) : MediaDataSource() {
    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
        if (position >= data.size) return -1
        val count = minOf(size.toLong(), data.size - position).toInt()
        data.copyInto(buffer, offset, position.toInt(), position.toInt() + count)
        return count
    }

    override fun getSize(): Long = data.size.toLong()

    override fun close() {}
}

private val WEBP_LOSSY = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
    Bitmap.CompressFormat.WEBP_LOSSY
} else {
    @Suppress("DEPRECATION")
    Bitmap.CompressFormat.WEBP
}

private const val FRAMES_PER_BATCH = 8
private const val FRAME_QUALITY = 75
private const val FLAG_ANIMATION = 0x02
private const val FLAG_NO_BLEND = 0x02
