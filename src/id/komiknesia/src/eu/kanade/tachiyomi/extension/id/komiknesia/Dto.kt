package eu.kanade.tachiyomi.extension.id.komiknesia

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
class EncryptedEnvelopeDto(
    val data: String,
    val time: Double,
)

@Serializable
class PayloadDto<T>(
    val data: T,
    val meta: MetaDto? = null,
)

@Serializable
class MetaDto(
    val page: Int,
    @SerialName("total_pages")
    val totalPages: Int,
)

@Serializable
class MangaDto(
    val title: String,
    val slug: String,
    @SerialName("alternative_name")
    private val alternativeName: String? = null,
    private val author: String? = null,
    private val sinopsis: String? = null,
    private val cover: String? = null,
    private val status: String? = null,
    private val genres: List<GenreDto>? = emptyList(),
    val chapters: List<ChapterDto>? = emptyList(),
) {
    companion object {
        private val PARAGRAPH_REGEX = Regex("</?p\\s*/?>")
    }

    fun toSManga() = SManga.create().apply {
        url = slug
        title = this@MangaDto.title
        thumbnailUrl = cover
        author = this@MangaDto.author
        description = buildString {
            sinopsis?.let {
                append(it.replace(PARAGRAPH_REGEX, "").trim())
            }
            if (!alternativeName.isNullOrBlank()) {
                if (isNotEmpty()) append("\n\n")
                append("Alternative Names:")
                alternativeName.split(",").map { it.trim() }.filter { it.isNotBlank() }.forEach {
                    append("\n$it")
                }
            }
        }
        genres = this@MangaDto.genres?.map { it.name }.orEmpty()
        status = when (this@MangaDto.status?.lowercase()) {
            "ongoing" -> SManga.Status.ONGOING
            "completed" -> SManga.Status.COMPLETED
            "hiatus" -> SManga.Status.ON_HIATUS
            else -> SManga.Status.UNKNOWN
        }
    }
}

@Serializable
class ChapterDto(
    private val number: String,
    private val title: String,
    private val slug: String,
    @SerialName("created_at")
    private val createdAt: DateDto? = null,
    @SerialName("scheduled_release_at")
    private val scheduledReleaseAt: DateDto? = null,
) {
    fun toSChapter() = SChapter.create().apply {
        url = slug
        val releaseTime = (scheduledReleaseAt?.time ?: createdAt?.time ?: 0L) * 1000L
        // Lock logic disabled: despite being marked as premium/locked on the website,
        // locked chapters can still be fetched directly from the backend API without authorization.
        // val isLocked = releaseTime > 0L && (System.currentTimeMillis() - releaseTime < 2 * 60 * 60 * 1000L)
        // name = if (isLocked) "🔒 $title" else title
        name = title
        chapterNumber = this@ChapterDto.number.toFloatOrNull() ?: -1f
        dateUpload = releaseTime
    }
}

@Serializable
class DateDto(
    val time: Long,
)

@Serializable
class PageListDto(
    val images: List<String>,
)

@Serializable
class GenreDto(
    val id: Int,
    val name: String,
)
