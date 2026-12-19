package eu.kanade.tachiyomi.extension.en.fropi

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParse
import kotlinx.serialization.Serializable
import kotlin.time.Instant

private fun typeLabel(type: String?): String? = TYPES.firstOrNull { it.second.equals(type, ignoreCase = true) }?.first

// The site shows no rating chip for all-ages series
private fun ageLabel(ageRating: String?): String? = AGE_RATINGS.firstOrNull { it.second == ageRating && ageRating != "all_ages" }?.first

@Serializable
class PagedDto<T>(
    val items: List<T>,
    val nextCursor: String?,
)

@Serializable
class SeriesDto(
    val slug: String,
    val title: String,
    val altTitles: List<String> = emptyList(),
    val type: String?,
    val status: String?,
    val cover: CoverDto?,
    val genres: List<String> = emptyList(),
    val rating: Double?,
    val votes: Int?,
    val views: Int?,
    val likes: Int?,
    val year: Int?,
    val ageRating: String?,
    val description: String?,
    val authors: List<String> = emptyList(),
    val artists: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val publishers: List<String> = emptyList(),
) {
    fun toSManga(): SManga = SManga(
        url = slug,
        title = title,
        thumbnailUrl = cover?.url,
        author = authors.joinToString().ifEmpty { null },
        artist = artists.joinToString().ifEmpty { null },
        status = when (status?.lowercase()) {
            "ongoing" -> SManga.Status.ONGOING
            "completed" -> SManga.Status.COMPLETED
            "hiatus" -> SManga.Status.ON_HIATUS
            "cancelled" -> SManga.Status.CANCELLED
            else -> SManga.Status.UNKNOWN
        },
        description = MarkdownDescription.Builder()
            .info(ageLabel(ageRating))
            .description(description)
            .build(),
        altTitles = altTitles,
        rating = SManga.Rating.of(rating, max = 10, votes = votes),
        contentRating = when (ageRating) {
            "all_ages" -> SManga.ContentRating.Everyone
            "teen_13", "teen_15", "teen_16" -> SManga.ContentRating.Teen
            "mature_18" -> SManga.ContentRating.Mature
            "adult_21" -> SManga.ContentRating.Adults
            else -> null
        },
        stats = SManga.Stats(views = views?.toLong(), likes = likes?.toLong()),
        extraInfo = listOf(
            SManga.ExtraInfo("Year", year?.toString()),
            SManga.ExtraInfo("Publishers", publishers),
        ),
        genres = (listOfNotNull(typeLabel(type)) + genres + tags).distinctBy { it.lowercase() },
        originalLanguage = when (type?.lowercase()) {
            "manga" -> "ja"
            "manhwa" -> "ko"
            "manhua" -> "zh"
            else -> null
        },
    )
}

@Serializable
class CoverDto(
    val url: String,
)

@Serializable
class UpdateDto(
    val series: SeriesDto,
)

@Serializable
class SimilarDto(
    val items: List<UpdateDto>,
)

@Serializable
class ChapterDto(
    val id: String,
    val number: Float,
    val season: Int?,
    val title: String?,
    val translator: String?,
    val access: AccessDto,
    val publishedAt: String?,
    val thumbnail: CoverDto?,
) {
    fun toSChapter(slug: String): SChapter = SChapter(
        url = "$slug/$id",
        name = buildString {
            if (access.locked) append("🔒 ")
            if (season != null) append("Season $season ")
            append("Chapter ${number.toString().removeSuffix(".0")}")
            title?.let { append(": $it") }
        },
        chapterNumber = number,
        scanlators = listOfNotNull(translator),
        dateUpload = Instant.tryParse(publishedAt),
        thumbnail = thumbnail?.let { SChapter.Thumbnail(it.url) },
    )
}

@Serializable
class AccessDto(
    val locked: Boolean,
)

@Serializable
class GenresDto(
    val items: List<String>,
)

@Serializable
class ChapterDetailDto(
    val pages: List<PageDto>,
)

@Serializable
class PageDto(
    val url: String,
)
