package eu.kanade.tachiyomi.extension.pt.leituramanga

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.time.Instant

@Serializable
class MangaResponseDto<T>(
    val data: T,
)

@Serializable
class MangaListDto(
    val data: List<MangaDto>,
    val pagination: PaginationDto,
)

@Serializable
class PaginationDto(
    val page: Int,
    val totalPage: Int,
)

@Serializable
class MangaDto(
    @SerialName("_id") val id: String,
    private val title: String,
    val slug: String,
    private val authors: List<NameDto>?,
    private val description: String?,
    private val status: Int?,
    private val genres: List<NameDto>?,
    private val alternativeTitles: List<String>?,
    private val coverImage: String?,
    val contentType: String?,
) {
    fun toSManga(cdnUrl: String) = SManga(
        url = "/manga/$slug",
        title = title,
        thumbnailUrl = coverImage?.let { "$cdnUrl/$it" },
        author = authors?.joinToString { it.name },
        description = MarkdownDescription.Builder()
            .description(description)
            .altTitles(alternativeTitles.orEmpty(), "Títulos alternativos")
            .build(),
        genres = genres?.map { it.name }.orEmpty(),
        status = when (status) {
            0, 1 -> SManga.Status.ONGOING
            2 -> SManga.Status.COMPLETED
            3 -> SManga.Status.CANCELLED
            4 -> SManga.Status.ON_HIATUS
            else -> SManga.Status.UNKNOWN
        },
    )
}

@Serializable
class GenreDto(
    @SerialName("_id") val id: String,
    val name: String,
    val slug: String,
)

@Serializable
class GenreListDto(
    val data: List<GenreDto>,
)

@Serializable
class NameDto(
    val name: String,
)

@Serializable
class ChapterListDto(
    val data: List<ChapterDto>,
)

@Serializable
class ChapterDto(
    private val chapterNumber: Double,
    private val title: String?,
    private val releaseDate: String,
) {
    fun toSChapter(mangaSlug: String): SChapter {
        val number = chapterNumber.toString().removeSuffix(".0")
        return SChapter(
            url = "/manga/$mangaSlug/chapter/$number",
            name = title ?: "Capítulo $number",
            chapterNumber = chapterNumber.toFloat(),
            dateUpload = Instant.tryParse(releaseDate),
        )
    }
}

@Serializable
class ChapterPageDto(
    val chapter: ChapterImagesDto,
)

@Serializable
class ChapterImagesDto(
    val images: List<ImageDto>,
)

@Serializable
class ImageDto(
    val url: String,
)
