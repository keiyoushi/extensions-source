package eu.kanade.tachiyomi.extension.en.manhwaz

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.time.Instant

@Serializable
class SeriesListDto(
    val items: List<SeriesDto>,
    @SerialName("total_pages") val totalPages: Int,
)

@Serializable
class RecommendationsDto(val items: List<SeriesDto>)

@Serializable
class SeriesDto(
    private val slug: String,
    private val title: String,
    @SerialName("cover_image_url") private val coverImageUrl: String?,
    private val description: String?,
    private val status: String?,
    @SerialName("media_type") private val mediaType: String?,
    @SerialName("content_rating") private val contentRating: String?,
    @SerialName("rated_avg") private val ratedAvg: Double?,
    @SerialName("rated_count") private val ratedCount: Int?,
    @SerialName("view_count") private val viewCount: Long?,
    @SerialName("bookmark_count") private val bookmarkCount: Long?,
    @SerialName("release_year") private val releaseYear: Int?,
    private val genres: List<String> = emptyList(),
    @SerialName("alternative_titles") private val alternativeTitles: List<String> = emptyList(),
    private val authors: List<AuthorDto> = emptyList(),
) {
    fun toSManga() = SManga(
        url = "/webtoon/$slug",
        title = title,
        altTitles = alternativeTitles,
        thumbnailUrl = coverImageUrl,
        author = authors.namesOf("author"),
        artist = authors.namesOf("artist"),
        status = when (status?.lowercase()) {
            "ongoing" -> SManga.Status.ONGOING
            "completed" -> SManga.Status.COMPLETED
            "hiatus" -> SManga.Status.ON_HIATUS
            "cancelled" -> SManga.Status.CANCELLED
            "upcoming" -> SManga.Status.UPCOMING
            else -> SManga.Status.UNKNOWN
        },
        originalLanguage = mediaType?.lowercase()?.let { type ->
            when {
                "manhwa" in type -> "ko"
                "manhua" in type -> "zh"
                "manga" in type -> "ja"
                else -> null
            }
        },
        contentRating = when (contentRating) {
            "safe" -> SManga.ContentRating.Everyone
            "suggestive" -> SManga.ContentRating.Teen
            "adult", "erotica" -> SManga.ContentRating.Adults
            else -> null
        },
        rating = SManga.Rating.of(ratedAvg?.takeIf { ratedCount != 0 }, 5, ratedCount),
        description = MarkdownDescription.Builder().description(description).build(),
        genres = genres,
        extraInfo = listOf(SManga.ExtraInfo("Year", releaseYear?.toString())),
        stats = SManga.Stats(views = viewCount, followers = bookmarkCount),
    )

    private fun List<AuthorDto>.namesOf(role: String) = filter { role in it.roles }.joinToString { it.name }.ifEmpty { null }
}

@Serializable
class AuthorDto(val name: String, val roles: List<String>)

@Serializable
class ChapterListDto(
    val items: List<ChapterDto>,
    @SerialName("total_pages") val totalPages: Int,
)

@Serializable
class ChapterDto(
    val id: Long,
    private val slug: String,
    private val title: String,
    @SerialName("chapter_number") val chapterNumber: Double?,
    @SerialName("sort_order") val sortOrder: Int,
    @SerialName("uploaded_label") private val uploadedLabel: String?,
    @SerialName("view_count") private val viewCount: Long?,
) {
    fun toSChapter(mangaSlug: String) = SChapter(
        url = "/webtoon/$mangaSlug/$slug",
        name = title.trim(),
        // The API cuts decimals ("Chapter 1.9" is 1.000), the title has them
        number = if (chapterNumber == null) null else Double.NaN,
        dateUpload = Instant.tryParse(uploadedLabel),
        stats = SChapter.Stats(views = viewCount),
    )
}

@Serializable
class PageListDto(val pages: List<PageDto>)

@Serializable
class PageDto(@SerialName("image_url") val imageUrl: String)
