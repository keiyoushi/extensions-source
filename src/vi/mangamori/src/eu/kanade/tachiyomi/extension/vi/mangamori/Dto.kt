package eu.kanade.tachiyomi.extension.vi.mangamori

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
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
    private val author: String?,
) {
    fun toSManga() = SManga(
        url = slug,
        title = title,
        thumbnailUrl = thumbnail,
        author = author,
    )
}

@Serializable
class ChapterPayload(
    private val chapters: List<ChapterDto>,
    private val rawChapters: List<ChapterDto>,
    private val uploaderNames: Map<String, String> = emptyMap(),
    private val fallbackUploaderName: String?,
) {
    fun toSChapterList(slug: String): List<SChapter> = buildList {
        chapters.mapTo(this) { it.toSChapter(slug, "VietSub", uploaderNames, fallbackUploaderName) }
        rawChapters.mapTo(this) { it.toSChapter(slug, "Raw", uploaderNames, fallbackUploaderName, raw = true) }
    }.sortedByDescending { it.number ?: -1.0 }
}

@Serializable
class ChapterDto(
    private val chapterNumber: Double,
    private val title: String?,
    private val createdAt: String?,
    private val uploaderId: String?,
    @SerialName("_count") private val count: ChapterCountDto?,
) {
    fun toSChapter(
        slug: String,
        chapterLanguage: String,
        uploaderNames: Map<String, String> = emptyMap(),
        fallbackUploaderName: String? = null,
        raw: Boolean = false,
    ): SChapter {
        val number = chapterNumber.toString().removeSuffix(".0")
        val chapterName = buildString {
            append("Ch. ", number, " (", chapterLanguage, ")")
            title?.takeIf(String::isNotBlank)?.let { append(" - ", it) }
        }
        return SChapter(
            url = "$slug/$number${if (raw) "?mode=raw" else ""}",
            name = chapterName,
            number = chapterNumber,
            scanlators = listOfNotNull(
                uploaderId?.let { uploaderNames[it] }?.takeIf { it.isNotBlank() }
                    ?: fallbackUploaderName?.takeIf { it.isNotBlank() }
                    ?: chapterLanguage,
            ),
            dateUpload = Instant.tryParse(createdAt),
            stats = SChapter.Stats(views = count?.views),
        )
    }
}

@Serializable
class ChapterCountDto(
    val views: Long?,
)

@Serializable
class ReaderPayload(
    val chapter: ReaderChapter,
    val encryptedMap: String?,
    val mapNonce: String?,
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
    val scrambleRows: Int?,
    val scrambleCols: Int?,
)
