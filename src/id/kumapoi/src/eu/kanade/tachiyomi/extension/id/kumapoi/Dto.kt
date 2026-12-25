package eu.kanade.tachiyomi.extension.id.kumapoi

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.time.Instant

@Serializable
class BootstrapDto(
    val popularSidebar: PopularDto,
    val genres: List<GenreDto>,
)

@Serializable
class GenreDto(val name: String)

@Serializable
class PopularDto(val all: List<SeriesItemDto>)

@Serializable
class LatestDto(
    val items: List<SeriesItemDto>,
    val page: Int,
    val totalPages: Int,
)

@Serializable
class SeriesItemDto(
    private val slug: String,
    private val title: String,
    @SerialName("cover_image") private val coverImage: String?,
) {
    fun toSManga(baseUrl: String) = SManga(
        url = "/manga/$slug/",
        title = title,
        thumbnailUrl = coverImage?.let { baseUrl + it },
    )
}

@Serializable
class SeriesDto(
    val series: SeriesDetailsDto,
    val chapters: List<ChapterDto>,
)

@Serializable
class SeriesDetailsDto(
    val slug: String,
    private val title: String,
    @SerialName("alt_title") private val altTitle: String?,
    @SerialName("cover_image") private val coverImage: String?,
    private val status: String?,
    private val type: String?,
    private val author: String?,
    private val artist: String?,
    private val genres: String?,
    private val synopsis: String?,
    private val views: Long?,
) {
    fun toSManga(baseUrl: String) = SManga(
        url = "/manga/$slug/",
        title = title,
        altTitles = altTitle?.split("/", ",")?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty(),
        thumbnailUrl = coverImage?.let { baseUrl + it },
        author = author?.takeUnless { it in PLACEHOLDERS },
        artist = artist?.takeUnless { it in PLACEHOLDERS },
        genres = listOfNotNull(type).plus(genres?.split(",").orEmpty())
            .map { it.trim() }.filter { it.isNotEmpty() }.distinct(),
        status = when (status) {
            "Ongoing" -> SManga.Status.ONGOING
            "Completed" -> SManga.Status.COMPLETED
            "Hiatus" -> SManga.Status.ON_HIATUS
            else -> SManga.Status.UNKNOWN
        },
        originalLanguage = when (type) {
            "Manga", "Doujinshi" -> "ja"
            "Manhwa" -> "ko"
            "Manhua" -> "zh"
            else -> null
        },
        stats = SManga.Stats(views = views),
        description = MarkdownDescription.Builder().description(synopsis).build(),
    )
}

// The site fills unknown credits with these
private val PLACEHOLDERS = setOf("", "-", "N/A")

@Serializable
class ChapterDto(
    @SerialName("chapter_number") private val chapterNumber: String,
    private val title: String,
    @SerialName("published_at") private val publishedAt: String?,
) {
    fun toSChapter(slug: String) = SChapter(
        url = "/read/$slug/chapter-$chapterNumber",
        name = title,
        number = chapterNumber.substringBefore(' ').toDoubleOrNull() ?: Double.NaN,
        dateUpload = Instant.tryParse(publishedAt),
    )
}

@Serializable
class ReadDto(val chapter: ReadChapterDto)

@Serializable
class ReadChapterDto(val images: List<String>)
