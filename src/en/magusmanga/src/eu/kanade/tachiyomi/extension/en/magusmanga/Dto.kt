package eu.kanade.tachiyomi.extension.en.magusmanga

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParse
import kotlinx.serialization.Serializable
import org.jsoup.Jsoup
import kotlin.time.Instant

@Serializable
class SeriesPageDto(
    val data: List<SeriesDto>,
    val next: Int?,
)

@Serializable
class SeriesDto(
    private val id: Int,
    private val slug: String,
    private val title: String,
    private val cover: String?,
    private val type: String,
    private val status: String,
) {
    val isNovel get() = type == "NOVEL"

    fun toSManga() = SManga(
        url = "$slug#$id",
        title = title,
        thumbnailUrl = cover,
        status = statusOf(status),
    )
}

@Serializable
class SeriesDetailsDto(
    private val id: Int,
    private val slug: String,
    private val title: String,
    private val alternativeTitles: String?,
    private val description: String?,
    private val author: String?,
    private val artist: String?,
    private val cover: String?,
    private val type: String,
    private val status: String,
    private val releaseDate: String?,
    private val genres: List<GenreDto>,
    private val stats: StatsDto,
) {
    val isNovel get() = type == "NOVEL"

    fun toSManga(baseUrl: String) = SManga(
        url = "$slug#$id",
        title = title,
        thumbnailUrl = cover,
        author = author,
        artist = artist,
        status = statusOf(status),
        genres = (listOf(type.lowercase().replaceFirstChar(Char::titlecase)) + genres.map { it.name }).distinct(),
        originalLanguage = when (type.lowercase()) {
            "manga" -> "ja"
            "manhwa" -> "ko"
            "manhua" -> "zh"
            else -> null
        },
        description = MarkdownDescription.Builder()
            .description(description?.let { Jsoup.parseBodyFragment(it, baseUrl).body() })
            .build(),
        altTitles = alternativeTitles?.lines().orEmpty(),
        rating = SManga.Rating.of(stats.averageRating, max = 5, votes = stats.reviewCount),
        extraInfo = listOf(SManga.ExtraInfo("Released", releaseDate)),
    )
}

@Serializable
class StatsDto(
    val averageRating: Float?,
    val reviewCount: Int,
)

@Serializable
class GenreDto(
    val name: String,
    val slug: String,
)

@Serializable
class ChapterPageDto(
    val data: List<ChapterDto>,
    val nextCursor: String?,
)

@Serializable
class ChapterDto(
    private val id: Int,
    private val slug: String,
    private val number: Float,
    private val title: String?,
    private val createdAt: String,
    val requiresPurchase: Boolean,
) {
    fun toSChapter(seriesSlug: String): SChapter {
        val numberText = number.toString().removeSuffix(".0")
        val prefix = if (requiresPurchase) "🔒 " else ""
        val suffix = title?.takeIf { it.isNotEmpty() }?.let { " - $it" }.orEmpty()
        return SChapter(
            url = "/series/$seriesSlug/$slug#$id",
            name = "${prefix}Chapter $numberText$suffix",
            chapterNumber = number,
            dateUpload = Instant.tryParse(createdAt),
        )
    }
}

@Serializable
class ChapterImagesDto(
    val images: List<ImageDto>,
)

@Serializable
class ImageDto(
    val url: String,
    val order: Int,
)

private fun statusOf(status: String) = when (status) {
    "ONGOING", "MASS_RELEASED" -> SManga.Status.ONGOING
    "COMING_SOON" -> SManga.Status.UPCOMING
    "COMPLETED" -> SManga.Status.COMPLETED
    "HIATUS" -> SManga.Status.ON_HIATUS
    "CANCELLED" -> SManga.Status.CANCELLED
    "DROPPED" -> SManga.Status.DROPPED
    else -> SManga.Status.UNKNOWN
}
