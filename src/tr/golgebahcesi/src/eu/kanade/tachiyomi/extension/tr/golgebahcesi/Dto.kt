package eu.kanade.tachiyomi.extension.tr.golgebahcesi

import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import kotlinx.serialization.Serializable

@Serializable
class SeriesDto(
    val slug: String,
    val title: String,
    val alternativeTitles: List<String> = emptyList(),
    val description: String?,
    val coverImage: String?,
    val cover: String?,
    val rating: Float?,
    val ratingCount: Int?,
    val type: String?,
    val status: String?,
    val genres: List<String>,
    val author: String?,
    val artist: String?,
) {
    fun toSManga() = SManga(
        url = slug,
        title = title,
        thumbnailUrl = coverImage ?: cover,
        author = author?.ifEmpty { null },
        artist = artist?.ifEmpty { null },
        status = parseStatus(status),
        genre = buildGenre(genres, type),
        description = MarkdownDescription.Builder()
            .rating(rating?.takeIf { ratingCount != 0 }, votes = ratingCount)
            .description(description)
            .altTitles(alternativeTitles, "Alternatif Adlar")
            .build(),
    )

    private fun parseStatus(status: String?): SManga.Status = when (status) {
        "ONGOING" -> SManga.Status.ONGOING
        "COMPLETED" -> SManga.Status.COMPLETED
        "HIATUS" -> SManga.Status.ON_HIATUS
        "DROPPED" -> SManga.Status.CANCELLED
        else -> SManga.Status.UNKNOWN
    }

    private fun buildGenre(genres: List<String>, type: String?) = (genres + listOfNotNull(type?.lowercase()?.replaceFirstChar { it.uppercase() }))
        .distinctBy { it.lowercase() }
        .joinToString()
}

@Serializable
class SeriesListResponse(
    val data: List<SeriesDto>,
    val pagination: PaginationDto,
)

@Serializable
class PaginationDto(
    val currentPage: Int,
    val totalPages: Int,
)

@Serializable
class ChapterDto(
    val id: String,
    val seriesSlug: String,
    val number: Float,
    val title: String,
    val slug: String,
    val pages: List<PageDto>?,
    val deliverySystem: String?,
    val isLocked: Boolean,
    val releaseDate: String?,
    val createdAt: String?,
)

@Serializable
class PageDto(
    val index: Int,
    val url: String,
)

@Serializable
class Recommended(
    val recommendations: List<SeriesDto>,
)

@Serializable
class Genre(
    val name: String,
    val slug: String,
)
