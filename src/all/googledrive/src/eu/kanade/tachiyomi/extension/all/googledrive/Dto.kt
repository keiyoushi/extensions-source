package eu.kanade.tachiyomi.extension.all.googledrive

import keiyoushi.source.model.SManga
import keiyoushi.utils.escapeMarkdown
import keiyoushi.zip.ZipDirectory
import keiyoushi.zip.dataRange
import kotlinx.serialization.Serializable
import org.jsoup.nodes.Document

class DriveFolder(val title: String, val files: List<DriveFile>)

class DriveFile(val id: String, val name: String, val isFolder: Boolean, val modified: String?) {
    val extension get() = if (isFolder) "" else name.extension
    val isImage get() = !isFolder && name.isImageName()
    val isArchive get() = extension in ARCHIVE_EXTENSIONS
    val isUnsupported get() = extension in UNSUPPORTED_EXTENSIONS
    val isComicInfo get() = !isFolder && name.isComicInfoName()
    val baseName get() = if (isFolder) name else name.substringBeforeLast('.')
}

/** A CBZ on Drive: the URL its entries are range-fetched from, and its central directory. */
class RemoteZip(val url: String, val directory: ZipDirectory)

// Image page inside a CBZ, carried in the page URL's fragment for ZipInterceptor
@Serializable
class ZipImage(
    val name: String,
    val offset: Long,
    val compressedSize: Long,
    val method: Int,
    val localHeaderAllowance: Int,
) {
    fun dataRange() = dataRange(offset, compressedSize, localHeaderAllowance)
}

// Mihon local source's legacy details.json
@Serializable
class DetailsJson(
    private val title: String?,
    private val author: String?,
    private val artist: String?,
    private val description: String?,
    private val genre: List<String>?,
    private val status: Int?,
) {
    fun applyTo(manga: SManga) {
        title?.let { manga.title = it }
        author?.let { manga.author = it }
        artist?.let { manga.artist = it }
        description?.let { manga.description = it.escapeMarkdown() }
        genre?.let { manga.genres = it }
        status?.let { manga.status = SManga.Status.entries.getOrNull(it) ?: SManga.Status.UNKNOWN }
    }
}

// Same mapping as Mihon's SManga.copyFromComicInfo
fun Document.applyComicInfo(manga: SManga) {
    // *| matches the tachiyomi-namespaced tags, such as ty:Categories, as well as plain ones
    fun tag(name: String, keepLines: Boolean = false) = selectFirst("ComicInfo > *|$name")
        ?.let { if (keepLines) it.wholeText().trim() else it.text() }
        ?.takeIf { it.isNotBlank() }

    tag("Series")?.let { manga.title = it }
    tag("Writer")?.let { manga.author = it }
    tag("Summary", keepLines = true)?.let { manga.description = it.escapeMarkdown() }
    listOfNotNull(tag("Genre"), tag("Tags"), tag("Categories"))
        .flatMap { it.split(',') }
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinct()
        .takeIf { it.isNotEmpty() }
        ?.let { manga.genres = it }
    listOfNotNull(tag("Penciller"), tag("Inker"), tag("Colorist"), tag("Letterer"), tag("CoverArtist"))
        .flatMap { it.split(", ") }
        .map { it.trim() }
        .distinct()
        .joinToString()
        .takeIf { it.isNotEmpty() }
        ?.let { manga.artist = it }
    // Only "YesAndRightToLeft" states a direction; "Yes" just says the entry is manga
    if (tag("Manga") == "YesAndRightToLeft") manga.readingMode = SManga.ReadingMode.RightToLeft
    manga.status = when (tag("PublishingStatusTachiyomi")) {
        "Ongoing" -> SManga.Status.ONGOING
        "Completed" -> SManga.Status.COMPLETED
        "Licensed" -> SManga.Status.LICENSED
        "Publishing finished" -> SManga.Status.PUBLISHING_FINISHED
        "Cancelled" -> SManga.Status.CANCELLED
        "On hiatus" -> SManga.Status.ON_HIATUS
        else -> SManga.Status.UNKNOWN
    }
}

val String.extension get() = substringAfterLast('.', "").lowercase()

// Leaves out hidden files and the macOS resource forks archivers add
fun String.isImageName() = extension in IMAGE_EXTENSIONS &&
    split('/').none { it.startsWith('.') || it == "__MACOSX" }

fun String.isComicInfoName() = equals(COMIC_INFO, ignoreCase = true)

private const val COMIC_INFO = "ComicInfo.xml"
private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "gif", "avif", "jxl", "bmp", "heic", "heif")
private val ARCHIVE_EXTENSIONS = setOf("cbz", "zip")
private val UNSUPPORTED_EXTENSIONS = setOf("cbr", "rar", "cb7", "7z", "cbt", "tar", "pdf", "epub")
