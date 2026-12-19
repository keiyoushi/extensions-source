package eu.kanade.tachiyomi.extension.id.sektedoujin

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrl
import kotlin.time.Instant

@Serializable
class BootstrapDto(
    val popularSidebar: PopularDto,
    val genres: List<GenreDto>,
)

@Serializable
class PopularDto(
    val all: List<MangaDto>,
)

@Serializable
class GenreDto(
    val name: String,
)

@Serializable
class LatestDto(
    val items: List<MangaDto>,
    val totalPages: Int,
)

@Serializable
class MangaDto(
    private val slug: String,
    private val title: String,
    @SerialName("cover_image") private val coverImage: String,
) {
    fun toSManga(baseUrl: String) = SManga(
        url = "/manga/$slug",
        title = title,
        thumbnailUrl = baseUrl.toHttpUrl().resolve(coverImage).toString(),
    )
}

@Serializable
class SeriesDto(
    val series: SeriesDetailsDto,
    val chapters: List<ChapterDto>,
)

@Serializable
class SeriesDetailsDto(
    private val slug: String,
    private val title: String,
    @SerialName("alt_title") private val altTitle: String?,
    @SerialName("cover_image") private val coverImage: String,
    private val status: String?,
    private val type: String?,
    private val author: String?,
    private val artist: String?,
    private val genres: String?,
    private val synopsis: String?,
) {
    fun toSManga(baseUrl: String) = SManga(
        url = "/manga/$slug",
        title = title,
        thumbnailUrl = baseUrl.toHttpUrl().resolve(coverImage).toString(),
        author = author?.takeUnless { it == "-" },
        artist = artist?.takeUnless { it == "-" },
        genres = listOfNotNull(type) + genres?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty(),
        originalLanguage = when (type?.lowercase()) {
            "manga" -> "ja"
            "manhwa" -> "ko"
            "manhua" -> "zh"
            else -> null
        },
        status = when (status) {
            "Ongoing" -> SManga.Status.ONGOING
            "Completed" -> SManga.Status.COMPLETED
            "Hiatus" -> SManga.Status.ON_HIATUS
            else -> SManga.Status.UNKNOWN
        },
        altTitles = altTitle?.split(",").orEmpty(),
        description = MarkdownDescription.Builder()
            .description(synopsis)
            .build(),
    )
}

@Serializable
class ChapterDto(
    @SerialName("chapter_number") private val chapterNumber: String,
    private val title: String,
    @SerialName("published_at") private val publishedAt: String?,
) {
    fun toSChapter(seriesSlug: String) = SChapter(
        url = "/read/$seriesSlug/chapter-$chapterNumber",
        name = title,
        chapterNumber = NUMBER_REGEX.find(chapterNumber)?.value?.toFloatOrNull() ?: -1f,
        dateUpload = Instant.tryParse(publishedAt),
    )
}

private val NUMBER_REGEX = Regex("""\d+(\.\d+)?""")

@Serializable
class ReadDto(
    val chapter: ReadChapterDto,
)

@Serializable
class ReadChapterDto(
    val images: List<String>,
)
