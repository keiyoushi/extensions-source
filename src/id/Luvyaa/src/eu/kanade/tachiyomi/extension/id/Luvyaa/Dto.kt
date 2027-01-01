@file:Suppress("ktlint:standard:package-name")

package eu.kanade.tachiyomi.extension.id.Luvyaa

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.comicTypeLanguage
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl
import kotlin.time.Clock
import kotlin.time.Instant

@Serializable
class DataDto<T>(
    val data: T,
)

@Serializable
class ComicListDto(
    val data: List<ComicDto>,
    val pagination: PaginationDto,
)

@Serializable
class PaginationDto(
    val totalPages: Int,
)

@Serializable
class ComicDto(
    private val publicId: String,
    private val title: String,
    private val type: String,
    private val status: String,
    private val coverPath: String?,
    private val ratingAvg: Double,
    private val ratingCount: Int,
    private val viewCount: Long,
    private val isProject: Boolean,
    private val isNsfw: Boolean,
    private val genres: List<GenreDto>,
    // Only on the series endpoint
    private val alternativeTitles: List<String>?,
    private val sinopsis: String?,
    private val author: String?,
    private val artist: String?,
    private val releaseYear: Int?,
    val chapters: List<ChapterDto>?,
) {
    fun toSManga(siteUrl: HttpUrl) = SManga(
        url = publicId,
        title = title,
        altTitles = alternativeTitles.orEmpty(),
        thumbnailUrl = coverPath?.let {
            // The site serves its uploads from /media
            siteUrl.resolve(it.replace(UPLOADS_REGEX) { match -> if (match.groupValues[1].isEmpty()) "/media/" else "/media/c/" })
        }?.toString(),
        author = author,
        artist = artist,
        status = when (status) {
            "ongoing" -> SManga.Status.ONGOING
            "completed" -> SManga.Status.COMPLETED
            "hiatus" -> SManga.Status.ON_HIATUS
            "cancelled" -> SManga.Status.CANCELLED
            else -> SManga.Status.UNKNOWN
        },
        originalLanguage = comicTypeLanguage(type),
        contentRating = if (isNsfw) SManga.ContentRating.Adults else null,
        rating = if (ratingCount > 0) SManga.Rating.of(ratingAvg, 10, ratingCount) else null,
        description = MarkdownDescription.Builder().description(sinopsis).build(),
        genres = (listOf(type.replaceFirstChar(Char::uppercase)) + genres.map { it.name }).distinct(),
        extraInfo = listOf(
            SManga.ExtraInfo("Tahun Rilis", releaseYear?.toString()),
            SManga.ExtraInfo("Sumber", if (isProject) "Project Luvyaa" else "Mirror"),
        ),
        stats = SManga.Stats(views = viewCount),
    )
}

@Serializable
class GenreDto(
    val name: String,
    val slug: String,
)

@Serializable
class ChapterDto(
    private val publicId: String,
    private val chapterNumber: Double,
    private val title: String?,
    private val isPremium: Boolean,
    private val freeAt: Instant?,
    private val viewCount: Long,
    private val createdAt: Instant,
) {
    // Early access chapters stay premium once their timer has run out
    private val contentAccess get() = when {
        !isPremium -> SChapter.ContentAccess.Open
        freeAt == null -> SChapter.ContentAccess.Locked
        freeAt > Clock.System.now() -> SChapter.ContentAccess.Scheduled(freeAt)
        else -> SChapter.ContentAccess.Open
    }

    fun toSChapter() = SChapter(
        url = publicId,
        name = listOfNotNull("Chapter ${chapterNumber.toString().removeSuffix(".0")}", title).joinToString(" - "),
        number = chapterNumber,
        dateUpload = createdAt.toEpochMilliseconds(),
        contentAccess = contentAccess,
        stats = SChapter.Stats(views = viewCount),
    )
}

@Serializable
class ImageListDto(
    val images: List<ImageDto>,
)

@Serializable
class ImageDto(
    private val pageNumber: Int,
    @SerialName("eu") private val encryptedUrl: String,
    @SerialName("sk") private val scrambleData: String?,
) {
    fun toUrl(siteUrl: HttpUrl, chapterId: String) = siteUrl.resolve(decryptUrl(encryptedUrl, chapterId, pageNumber))!!.newBuilder()
        .fragment("$chapterId/$pageNumber/${scrambleData.orEmpty()}")
        .build()
}

@Serializable
class ErrorResponseDto(
    val error: ErrorDto,
)

@Serializable
class ErrorDto(
    val code: String,
    val message: String,
    val details: ErrorDetailsDto?,
)

@Serializable
class ErrorDetailsDto(
    val turnstileSiteKey: String?,
)

private val UPLOADS_REGEX = Regex("^/uploads/(wp-legacy/)?")
