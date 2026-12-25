package eu.kanade.tachiyomi.extension.en.stonescape

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.time.Instant

@Serializable
class SeriesResponse(
    val data: List<SeriesDto>,
    val pagination: PaginationDto? = null,
)

@Serializable
class PaginationDto(
    private val page: Int? = null,
    private val totalPages: Int? = null,
) {
    val current: Int
        get() = page ?: 1

    val total: Int
        get() = totalPages ?: 1
}

@Serializable
class SeriesDto(
    private val title: String,
    private val slug: String,
    private val coverUrl: String? = null,
    private val description: String? = null,

    @SerialName("publicationStatus")
    private val status: String? = null,

    private val author: String? = null,
    private val artist: String? = null,
    private val genres: List<String>? = null,
) {

    fun toSManga(baseUrl: String) = SManga.create().apply {
        url = "/series/$slug"
        this.title = this@SeriesDto.title
        thumbnailUrl = coverUrl?.let { baseUrl + it }
    }

    fun toSMangaDetails(baseUrl: String) = toSManga(baseUrl).apply {
        description = this@SeriesDto.description

        status = when (this@SeriesDto.status?.lowercase()) {
            "ongoing" -> SManga.Status.ONGOING
            "completed" -> SManga.Status.COMPLETED
            "hiatus" -> SManga.Status.ON_HIATUS
            "cancelled" -> SManga.Status.CANCELLED
            "dropped" -> SManga.Status.DROPPED
            else -> SManga.Status.UNKNOWN
        }

        author = this@SeriesDto.author
        artist = this@SeriesDto.artist

        genres = this@SeriesDto.genres?.map { genreLabel(it) }.orEmpty()

        initialized = true
    }
}

@Serializable
class ChapterListResponse(
    val chapters: List<ChapterDto>,
)

@Serializable
class ChapterDto(
    private val chapterId: String,
    private val chapterNumber: String,
    private val title: String? = null,
    private val createdAt: String? = null,
    private val thumbnailUrl: String? = null,
) {

    fun toSChapter(seriesSlug: String, baseUrl: String) = SChapter.create().apply {
        val formattedNumber = this@ChapterDto.chapterNumber.toFloatOrNull()?.toString()?.removeSuffix(".0")
            ?: this@ChapterDto.chapterNumber

        url = "/series/$seriesSlug/ch-$formattedNumber#$chapterId"

        name = "Chapter $formattedNumber" +
            (
                if (title?.isNotEmpty() == true) {
                    " - $title"
                } else {
                    ""
                }
                )

        dateUpload = Instant.tryParse(createdAt)
        number = formattedNumber.toDoubleOrNull() ?: Double.NaN
        thumbnail = thumbnailUrl?.let { SChapter.Thumbnail(baseUrl + it, 202.0 / 120) }
    }
}

@Serializable
class ChapterDetailsDto(
    private val pages: List<PageDto> = emptyList(),
    private val images: List<PageDto> = emptyList(),
) {
    val allPages: List<PageDto>
        get() = pages.ifEmpty { images }
}

@Serializable
class PageDto(
    val pageNumber: Int = 0,
    val url: String,
)
