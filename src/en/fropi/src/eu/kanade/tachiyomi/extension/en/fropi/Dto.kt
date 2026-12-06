package eu.kanade.tachiyomi.extension.en.fropi

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import kotlinx.serialization.Serializable
import java.time.Instant

@Serializable
class SeriesDto(
    private val id: String,
    val slug: String,
    val title: String,
    private val altTitles: List<String> = emptyList(),
    val type: String? = null,
    val status: String? = null,
    val cover: CoverDto? = null,
    val genres: List<String> = emptyList(),
    private val rating: Double? = null,
    private val year: Int? = null,
    private val description: String? = null,
    val authors: List<String> = emptyList(),
    private val artists: List<String> = emptyList(),
    val chapterCount: Int? = null,
) {
    fun toSManga(): SManga = SManga.create().apply {
        url = slug
        title = this@SeriesDto.title
        thumbnailUrl = cover?.url
        description = this@SeriesDto.description
        genre = genres.joinToString()
        author = authors.joinToString().ifBlank { artists.joinToString() }
        artist = artists.joinToString()
        status = parseStatus(this@SeriesDto.status)
    }
}

@Serializable
class CoverDto(
    val url: String,
)

@Serializable
class SeriesListDto(
    val items: List<SeriesDto> = emptyList(),
    val nextCursor: String? = null,
)

@Serializable
class ChapterDto(
    val id: String,
    val number: Float,
    val season: Int = 1,
    val title: String? = null,
    val publishedAt: String? = null,
) {
    fun toSChapter(seriesSlug: String): SChapter = SChapter.create().apply {
        url = "$seriesSlug/$id"
        name = buildString {
            append("Chapter ")
            append(number.toString().removeSuffix(".0"))
            if (season > 1) append(" (Season $season)")
            if (!title.isNullOrBlank()) append(": $title")
        }
        dateUpload = publishedAt?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrDefault(0L) } ?: 0L
    }
}

@Serializable
class ChapterListDto(
    val items: List<ChapterDto> = emptyList(),
    val nextCursor: String? = null,
)

@Serializable
class ChapterDetailDto(
    private val chapter: ChapterDto? = null,
    val pages: List<PageDto> = emptyList(),
)

@Serializable
class PageDto(
    val url: String,
)

@Serializable
class GenresDto(
    val items: List<String> = emptyList(),
)

private fun parseStatus(status: String?): SManga.Status = when (status?.lowercase()) {
    "ongoing" -> SManga.Status.ONGOING
    "completed" -> SManga.Status.COMPLETED
    "hiatus" -> SManga.Status.ON_HIATUS
    "cancelled" -> SManga.Status.CANCELLED
    else -> SManga.Status.UNKNOWN
}
