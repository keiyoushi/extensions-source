package eu.kanade.tachiyomi.extension.en.getcomics

import keiyoushi.lib.rar.isRar
import keiyoushi.lib.rar.readRarDirectory
import keiyoushi.lib.rar.readRarEntry
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonString
import keiyoushi.zip.MAX_EOCD_SEARCH
import keiyoushi.zip.dataRange
import keiyoushi.zip.findEocd
import keiyoushi.zip.parseCentralDirectory
import keiyoushi.zip.range
import keiyoushi.zip.rangeSource
import keiyoushi.zip.readEntry
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.Serializable
import net.greypanther.natsort.CaseInsensitiveSimpleNaturalComparator
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import okio.buffer
import java.io.IOException
import java.net.URLConnection

/** An archive at [url], or one stored in it: [size] bytes from [start]. */
class RemoteFile(val url: HttpUrl, val head: ByteArray, val start: Long, val size: Long) {
    val isPdf get() = head.startsWith("%PDF")
}

// Where an image is in the archive, carried in the page URL's fragment for ArchivePageInterceptor
@Serializable
class ArchivePage(
    val name: String,
    val offset: Long,
    val size: Long,
    val method: Int = METHOD_STORED,
    val headerAllowance: Int = 0,
    val rarPrefix: ByteArray?,
)

/** Lists the images of CBZ and CBR files with range requests. */
class ArchiveReader(private val request: suspend (HttpUrl, LongRange) -> Response) {

    suspend fun open(url: HttpUrl): RemoteFile {
        val response = request(url, 0L..<HEAD_SIZE)
        val size = response.header("Content-Range")?.substringAfter('/')?.toLong()
        if (size == null) {
            response.close()
            throw IOException("This file is on ${url.host}, open the post in WebView to download it")
        }
        return RemoteFile(url, response.rangeSource().use { it.readByteArray() }, 0, size)
    }

    /** @throws UnsupportedOperationException if it's an archive whose pages can't be read one at a time */
    suspend fun pages(file: RemoteFile): List<String> = when {
        file.head.isRar() -> rarPages(file)
        file.head.startsWith("PK") -> zipPages(file)
        else -> throw UnsupportedOperationException("Unsupported file type")
    }

    private suspend fun rarPages(file: RemoteFile): List<String> {
        val directory = readRarDirectory(file.size) { range ->
            if (range.last < file.head.size) Buffer().write(file.head, range.first.toInt(), (range.last - range.first + 1).toInt()) else request(file.url, file.start + range.first..file.start + range.last).rangeSource()
        }
        return directory.entries
            .filter { it.name.isImage() || (it.name.isArchive() && it.storedRange != null) }
            .pagesOf({ it.name }) { entry ->
                if (entry.name.isImage()) {
                    val range = entry.dataRange
                    listOf(file.pageUrl(ArchivePage(entry.name, file.start + range.first, range.last + 1 - range.first, rarPrefix = directory.prefix)))
                } else {
                    nestedPages(file, entry.storedRange!!)
                }
            }
    }

    private suspend fun zipPages(file: RemoteFile): List<String> {
        val tailStart = maxOf(0, file.size - MAX_EOCD_SEARCH)
        val tail = file.read(tailStart..<file.size)
        val eocd = findEocd(tail)
        val inTail = eocd.recordOffset - eocd.cdSize.toInt()
        val directory = if (inTail >= 0) tail.copyOfRange(inTail, eocd.recordOffset) else file.read(eocd.cdOffset..<eocd.cdOffset + eocd.cdSize)

        return parseCentralDirectory(directory)
            .filter { it.name.isImage() || (it.name.isArchive() && it.method == METHOD_STORED) }
            .pagesOf({ it.name }) { entry ->
                val offset = entry.localHeaderOffset
                if (entry.name.isImage()) {
                    listOf(file.pageUrl(ArchivePage(entry.name, file.start + offset, entry.compressedSize, entry.method, entry.localHeaderAllowance, rarPrefix = null)))
                } else {
                    val header = Buffer().write(file.read(offset..<offset + LOCAL_HEADER_SIZE)).apply { skip(NAME_SIZE_OFFSET) }
                    val dataStart = offset + LOCAL_HEADER_SIZE + header.readShortLe() + header.readShortLe()
                    nestedPages(file, dataStart..<dataStart + entry.compressedSize)
                }
            }
    }

    private suspend fun <T> List<T>.pagesOf(name: (T) -> String, pages: suspend (T) -> List<String>): List<String> = coroutineScope {
        sortedWith(compareBy(NATURAL_ORDER, name)).map { async { pages(it) } }.awaitAll().flatten()
    }

    /** The pages of the archive at [range] of [file], none if it can't be read, as the ones beside it can be. */
    private suspend fun nestedPages(file: RemoteFile, range: LongRange): List<String> {
        val size = range.last + 1 - range.first
        val head = file.read(range.first..<range.first + minOf(size, HEAD_SIZE))
        return try {
            pages(RemoteFile(file.url, head, file.start + range.first, size))
        } catch (_: UnsupportedOperationException) {
            emptyList()
        }
    }

    private suspend fun RemoteFile.read(range: LongRange): ByteArray = request(url, start + range.first..start + range.last).rangeSource().use { it.readByteArray() }

    private fun RemoteFile.pageUrl(page: ArchivePage) = url.newBuilder().fragment(page.toJsonString()).build().toString()
}

class ArchivePageInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val page = request.url.fragment?.takeIf { it.startsWith("{") }?.parseAs<ArchivePage>() ?: return chain.proceed(request)
        val range = if (page.rarPrefix == null) dataRange(page.offset, page.size, page.headerAllowance) else page.offset..<page.offset + page.size
        val response = chain.proceed(request.newBuilder().range(range).build())
        if (!response.isSuccessful) return response

        val source = response.rangeSource()
        val image = if (page.rarPrefix == null) readEntry(source, page.size, page.method).buffer() else source.use { readRarEntry(it, page.rarPrefix) }
        return response.newBuilder()
            .code(200)
            .message("OK")
            .removeHeader("Content-Range")
            .removeHeader("Content-Length")
            .body(image.asResponseBody(URLConnection.guessContentTypeFromName(page.name)?.toMediaTypeOrNull()))
            .build()
    }
}

private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "gif", "avif", "jxl", "bmp")
private val ARCHIVE_EXTENSIONS = setOf("cbz", "zip", "cbr", "rar")

private val String.extension get() = substringAfterLast('.', "").lowercase()

private fun String.isImage() = extension in IMAGE_EXTENSIONS && "__MACOSX" !in this

private fun String.isArchive() = extension in ARCHIVE_EXTENSIONS && "__MACOSX" !in this

private fun ByteArray.startsWith(text: String) = decodeToString(0, minOf(size, text.length)) == text

private val NATURAL_ORDER: Comparator<String> = CaseInsensitiveSimpleNaturalComparator.getInstance()

private const val METHOD_STORED = 0
private const val HEAD_SIZE = 8192L
private const val LOCAL_HEADER_SIZE = 30
private const val NAME_SIZE_OFFSET = 26L
