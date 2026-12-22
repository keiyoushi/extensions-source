package eu.kanade.tachiyomi.extension.vi.mangamori

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.tryParse
import kotlinx.serialization.Serializable
import kotlin.time.Instant

@Serializable
class SearchResponse(
    val data: List<SearchComic>,
)

@Serializable
class SearchComic(
    private val slug: String,
    private val title: String,
    private val thumbnail: String,
    private val author: String? = null,
) {
    fun toSManga() = SManga.create().apply {
        url = slug
        title = this@SearchComic.title
        thumbnailUrl = thumbnail
        author = this@SearchComic.author
    }
}

@Serializable
class ChapterPayload(
    private val chapters: List<ChapterDto>,
    private val rawChapters: List<ChapterDto>,
) {
    fun toSChapterList(slug: String): List<SChapter> = buildList {
        chapters.mapTo(this) { it.toSChapter(slug, "VietSub") }
        rawChapters.mapTo(this) { it.toSChapter(slug, "Raw", raw = true) }
    }.sortedByDescending(SChapter::chapterNumber)
}

@Serializable
class ChapterDto(
    private val chapterNumber: Float,
    private val title: String? = null,
    private val createdAt: String? = null,
) {
    fun toSChapter(slug: String, chapterLanguage: String, raw: Boolean = false) = SChapter.create().apply {
        val number = this@ChapterDto.chapterNumber.toString().removeSuffix(".0")
        url = "$slug/$number${if (raw) "?mode=raw" else ""}"
        name = buildString {
            append("Ch. ", number, " (", chapterLanguage, ")")
            title?.takeIf(String::isNotBlank)?.let { append(" - ", it) }
        }
        chapterNumber = this@ChapterDto.chapterNumber
        scanlators = listOf(chapterLanguage)
        dateUpload = Instant.tryParse(createdAt)
    }
}

@Serializable
class ReaderPayload(
    val chapter: ReaderChapter,
    val encryptedMap: String? = null,
    val mapNonce: String? = null,
) {
    val rows = 8
    val cols = 8
}

@Serializable
class ReaderChapter(
    val pages: List<ReaderPage>,
)

@Serializable
class ReaderPage(
    val imageUrl: String,
    val pageOrder: Int,
    val isScrambled: Boolean = false,
    val scrambleRows: Int? = null,
    val scrambleCols: Int? = null,
)
