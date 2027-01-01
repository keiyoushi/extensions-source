package keiyoushi.lib.rar

import com.github.junrar.Archive
import com.github.junrar.exception.RarException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import okio.Buffer
import okio.BufferedSource
import java.io.IOException

/**
 * A file in a RAR.
 *
 * @property name the file's path
 * @property dataRange byte range to range-fetch for [readRarEntry] to read this entry
 * @property storedRange byte range of the file itself when the archive holds it uncompressed, else null
 */
class RarEntry(
    val name: String,
    val dataRange: LongRange,
    val storedRange: LongRange?,
)

/**
 * The files of a RAR.
 *
 * @property entries the files, in archive order
 * @property prefix the archive's first bytes, a few dozen, which [readRarEntry] needs
 */
class RarDirectory(
    val entries: List<RarEntry>,
    val prefix: ByteArray,
)

/**
 * Lists the files of a RAR 4 or 5 archive.
 *
 * A RAR has no central directory: a file's header comes right after the data of the file before it. They are followed
 * from several places in the archive at once, with a small read for each file.
 *
 * @param size the archive's size
 * @param fetch returns the bytes of an inclusive byte range; read fully and closed by this function
 * @return the parsed [RarDirectory]
 * @throws UnsupportedOperationException if it isn't a RAR, or one that is solid (its files are compressed as one) or has
 * encrypted headers
 * @throws IOException if its headers are corrupt
 */
suspend fun readRarDirectory(size: Long, fetch: suspend (LongRange) -> BufferedSource): RarDirectory = coroutineScope {
    suspend fun read(offset: Long, count: Int) = fetch(offset..<minOf(size, offset + count)).use { it.readByteArray() }

    // Padded, as an archive can be smaller than its first read
    val head = read(0, HEAD_SIZE).let { if (it.size < HEAD_SIZE) it.copyOf(HEAD_SIZE) else it }
    val format = RarFormat.of(head)
    val start = format.archiveHeaderEnd(head)

    suspend fun blockAt(offset: Long): LocatedBlock? {
        // Padded, as the last header can be shorter than the fields read from it
        val bytes = read(offset, MAX_HEADER_SIZE).copyOf(MAX_HEADER_SIZE)
        return format.block(bytes)?.let { LocatedBlock(offset, it) }
    }

    suspend fun findFile(segment: LongRange): Long? {
        for (offset in segment step SCAN_SIZE.toLong()) {
            val bytes = read(offset, SCAN_SIZE + MAX_HEADER_SIZE)
            val index = (0..<minOf(SCAN_SIZE.toLong(), segment.last + 1 - offset).toInt()).firstOrNull { format.isFileHeader(bytes, it) }
            if (index != null) return offset + index
        }
        return null
    }

    val count = (size / MIN_SEGMENT_SIZE).coerceIn(1, MAX_SEGMENTS)
    val segmentSize = (size - start) / count + 1
    val segments = List(count.toInt()) { index ->
        val segmentStart = start + index * segmentSize
        segmentStart..<minOf(size, segmentStart + segmentSize)
    }
    val found = segments.mapIndexed { index, segment ->
        async {
            buildList {
                var offset = if (index == 0) segment.first else findFile(segment)
                while (offset != null && offset in segment) {
                    val block = blockAt(offset) ?: break
                    add(block)
                    offset = block.end.takeUnless { block.value.isEnd }
                }
            }
        }
    }.awaitAll()

    // A segment can start in a RAR that is a file of this one, whose headers don't follow those of the segment before
    val blocks = mutableListOf<LocatedBlock>()
    var offset = start.toLong()
    for ((segment, segmentBlocks) in segments.zip(found)) {
        while (offset in segment && blocks.lastOrNull()?.value?.isEnd != true) {
            val following = segmentBlocks.dropWhile { it.offset != offset }
            blocks += following.ifEmpty { listOf(blockAt(offset) ?: throw IOException("Corrupt RAR archive")) }
            offset = blocks.last().end
        }
    }

    if (offset > size) throw IOException("Incomplete RAR archive")

    RarDirectory(blocks.mapNotNull { it.toEntry() }, head.copyOf(start))
}

private class LocatedBlock(val offset: Long, val value: RarBlock) {
    val end get() = offset + value.size

    fun toEntry(): RarEntry? {
        val name = value.name ?: return null
        return RarEntry(name, offset..<end, (offset + value.headerSize..<end).takeIf { value.isStored })
    }
}

/**
 * Decompresses one file in memory. Counterpart of [readRarDirectory], for an image interceptor.
 *
 * @param source the bytes of the entry's [dataRange][RarEntry.dataRange]; read fully, left open
 * @param prefix the archive's [RarDirectory.prefix]
 * @return the decompressed bytes
 * @throws IOException if the file is encrypted or its data is corrupt
 */
fun readRarEntry(source: BufferedSource, prefix: ByteArray): Buffer {
    // The start of the archive followed by one of its files is a RAR of that file
    val rar = Buffer().write(prefix).apply { writeAll(source) }
    try {
        return Archive(rar.inputStream()).use { archive ->
            val file = archive.nextFileHeader() ?: throw IOException("Corrupt RAR archive")
            Buffer().also { archive.extractFile(file, it.outputStream()) }
        }
    } catch (e: RarException) {
        throw IOException(e)
    }
}

private const val HEAD_SIZE = 8192
private const val SCAN_SIZE = 1024 * 1024
private const val MIN_SEGMENT_SIZE = 4 * 1024 * 1024L

// OkHttp's requests to a host at once
private const val MAX_SEGMENTS = 5L
