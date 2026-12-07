package eu.kanade.tachiyomi.extension.ar.ariatoon

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.time.Instant

@Serializable
class PaginatedResponseDto<T>(
    val data: List<T>? = null,
)

@Serializable
class ItemResponseDto<T>(
    val data: T,
)

@Serializable
class MangaDto(
    private val id: String,
    private val title: String,
    private val coverPath: String,
    private val author: String? = null,
    private val summary: String? = null,
    private val status: String? = null,
    private val announce: String? = null,
) {
    fun toSManga(cdnUrl: String) = SManga.create().apply {
        url = id
        this.title = this@MangaDto.title
        thumbnailUrl = "$cdnUrl/$coverPath"
        author = this@MangaDto.author
        this.status = when (this@MangaDto.status) {
            "ongoing" -> SManga.Status.ONGOING
            "completed" -> SManga.Status.COMPLETED
            "hiatus" -> SManga.Status.ON_HIATUS
            else -> SManga.Status.UNKNOWN
        }
        description = buildString {
            if (!summary.isNullOrBlank()) {
                append(summary)
            }
            if (!announce.isNullOrBlank()) {
                if (isNotEmpty()) append("\n\n")
                append("إعلان:\n", announce)
            }
        }
        initialized = true
    }
}

@Serializable
class ChapterDto(
    private val id: String,
    @SerialName("mangaID") private val mangaId: String,
    private val createdAt: String,
    private val title: String? = null,
    private val number: Float? = null,
) {
    fun toSChapter() = SChapter.create().apply {
        url = "$mangaId/episodes/$id"
        name = buildString {
            if (this@ChapterDto.number != null) {
                append("الفصل ")
                append(this@ChapterDto.number.toString().removeSuffix(".0"))
                if (!title.isNullOrBlank()) {
                    append(" - ")
                }
            }
            if (!title.isNullOrBlank()) {
                append(title)
            }
            if (isEmpty()) {
                append("الفصل")
            }
        }
        chapterNumber = this@ChapterDto.number ?: -1f
        dateUpload = Instant.parseOrNull(createdAt)?.toEpochMilliseconds() ?: 0L
    }
}

@Serializable
class EpisodeDetailsDto(
    val images: List<String> = emptyList(),
)
