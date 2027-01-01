package eu.kanade.tachiyomi.extension.pt.remangas

import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.comicTypeLanguage
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.time.Instant

@Serializable
class ComicListDto(
    val comics: List<ComicDto> = emptyList(),
    private val page: Int = 1,
    @SerialName("per_page") private val perPage: Int = PAGE_SIZE,
    @SerialName("total_pages") private val totalPages: Int = 0,
) {
    val hasNextPage get() = if (totalPages > 0) page < totalPages else comics.size >= perPage
}

@Serializable
class ComicDto(
    private val slug: String,
    private val title: String,
    @SerialName("title_alt") private val titleAlt: List<String>?,
    private val synopsis: String?,
    private val cover: String?,
    private val banner: String?,
    private val type: String?,
    private val status: String?,
    @SerialName("is_adult") private val isAdult: Boolean = false,
    @SerialName("release_year") private val releaseYear: Int?,
    @SerialName("average_rating") private val averageRating: Double = 0.0,
    @SerialName("rating_count") private val ratingCount: Int = 0,
    @SerialName("view_count") private val viewCount: Long = 0,
    @SerialName("follower_count") private val followerCount: Long = 0,
    private val authors: List<NamedDto> = emptyList(),
    private val artists: List<NamedDto> = emptyList(),
    private val genres: List<NamedDto> = emptyList(),
) {
    fun toSManga() = SManga(
        url = "/manga/$slug",
        title = title,
        thumbnailUrl = cover,
        banner = banner,
        author = authors.joinToString { it.name }.ifEmpty { null },
        artist = artists.joinToString { it.name }.ifEmpty { null },
        altTitles = titleAlt.orEmpty(),
        genres = listOfNotNull(type?.replaceFirstChar(Char::uppercase)) + genres.map(NamedDto::name),
        originalLanguage = comicTypeLanguage(type),
        contentRating = if (isAdult) SManga.ContentRating.Adults else null,
        rating = if (ratingCount > 0) SManga.Rating.of(averageRating, 10, ratingCount) else null,
        stats = SManga.Stats(views = viewCount.takeIf { it > 0 }, followers = followerCount.takeIf { it > 0 }),
        extraInfo = listOfNotNull(releaseYear?.let { SManga.ExtraInfo("Ano", it.toString()) }),
        status = when (status) {
            "ongoing" -> SManga.Status.ONGOING
            "completed" -> SManga.Status.COMPLETED
            "hiatus" -> SManga.Status.ON_HIATUS
            "cancelled" -> SManga.Status.CANCELLED
            else -> SManga.Status.UNKNOWN
        },
        description = MarkdownDescription.Builder().markdown(synopsis).build(),
    )
}

@Serializable
class NamedDto(
    val name: String,
    val slug: String = "",
)

@Serializable
class GenreListDto(
    val data: List<NamedDto> = emptyList(),
)

@Serializable
class RecentChaptersDto(
    private val data: List<RecentChapterDto> = emptyList(),
    private val page: Int = 1,
    @SerialName("per_page") private val perPage: Int = PAGE_SIZE,
    @SerialName("total_pages") private val totalPages: Int = 0,
) {
    val mangas get() = data.distinctBy(RecentChapterDto::comicSlug).map(RecentChapterDto::toSManga)
    val hasNextPage get() = if (totalPages > 0) page < totalPages else data.size >= perPage
}

@Serializable
class RecentChapterDto(
    @SerialName("comic_slug") val comicSlug: String,
    @SerialName("comic_title") private val comicTitle: String,
    @SerialName("comic_cover") private val comicCover: String?,
    @SerialName("comic_type") private val comicType: String?,
    @SerialName("is_adult") private val isAdult: Boolean = false,
) {
    fun toSManga() = SManga(
        url = "/manga/$comicSlug",
        title = comicTitle,
        thumbnailUrl = comicCover,
        genres = listOfNotNull(comicType?.replaceFirstChar(Char::uppercase)),
        originalLanguage = comicTypeLanguage(comicType),
        contentRating = if (isAdult) SManga.ContentRating.Adults else null,
    )
}

@Serializable
class ChapterListDto(
    val chapters: List<ChapterDto> = emptyList(),
)

@Serializable
class ChapterDto(
    private val id: String,
    private val number: Double,
    private val slug: String,
    private val title: String?,
    @SerialName("published_at") private val publishedAt: String?,
    @SerialName("view_count") private val viewCount: Long = 0,
    private val locked: Boolean = false,
) {
    fun toSChapter(mangaSlug: String) = SChapter(
        url = id,
        name = buildString {
            val numberText = number.formatted()
            append("Capítulo ", numberText)
            title?.trim()
                ?.takeIf { it.isNotEmpty() && it != numberText && !it.startsWith("Capítulo", ignoreCase = true) }
                ?.let { append(" - ", it) }
        },
        number = number,
        dateUpload = Instant.tryParse(publishedAt),
        stats = SChapter.Stats(views = viewCount.takeIf { it > 0 }),
    ).apply {
        if (locked) contentAccess = SChapter.ContentAccess.Locked
        memo = buildJsonObject {
            put("mangaSlug", mangaSlug)
            put("slug", slug)
        }
    }

    private fun Double.formatted(): String = toString().removeSuffix(".0")
}

@Serializable
class ChapterPagesDto(
    private val pages: List<PageDto> = emptyList(),
) {
    fun toPageList() = pages.sortedBy(PageDto::number)
        .mapIndexed { index, page -> Page(index, imageUrl = page.imageUrl) }
}

@Serializable
class PageDto(
    val number: Int = 0,
    @SerialName("image_url") val imageUrl: String,
)

const val PAGE_SIZE = 30
