package eu.kanade.tachiyomi.extension.id.hatsu

import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParse
import kotlinx.serialization.Serializable
import org.jsoup.Jsoup
import kotlin.time.Instant

@Serializable
class ResponseDto<T>(
    val success: Boolean,
    val message: String? = null,
    val data: T? = null,
)

@Serializable
class SearchDto(
    val mangas: List<MangaItemDto>,
    val total: Int,
)

@Serializable
class ProjectDto(
    val project: List<MangaItemDto>,
    val total: Int,
)

@Serializable
class MangaItemDto(
    private val title: String,
    private val slug: String,
    private val featuredImage: String? = null,
) {
    fun toSManga() = SManga.create().apply {
        url = slug
        title = this@MangaItemDto.title
        thumbnailUrl = featuredImage
    }
}

@Serializable
class MangaDetailDto(
    private val title: String,
    private val slug: String,
    private val description: String? = null,
    private val status: String? = null,
    private val type: String? = null,
    private val featuredImage: String? = null,
    private val metadata: MetadataDto? = null,
    val chapters: ChapterListDto,
) {
    fun toSManga() = SManga.create().apply {
        url = slug
        title = this@MangaDetailDto.title
        thumbnailUrl = featuredImage
        author = metadata?.author?.joinToString { it.name }
        artist = metadata?.artist?.joinToString { it.name }
        genres = metadata?.genre?.map { it.name }.orEmpty()
        originalLanguage = when (type?.lowercase()) {
            "manga" -> "ja"
            "manhwa" -> "ko"
            "manhua" -> "zh"
            else -> null
        }
        status = when (this@MangaDetailDto.status) {
            "ONGOING" -> SManga.Status.ONGOING
            "COMPLETED" -> SManga.Status.COMPLETED
            "HIATUS" -> SManga.Status.ON_HIATUS
            "CANCELLED" -> SManga.Status.CANCELLED
            else -> SManga.Status.UNKNOWN
        }
        rating = SManga.Rating.of(metadata?.score?.takeIf { it > 0 }, max = 10)
        altTitles = metadata?.alternateTitles.orEmpty().filterNot { it.equals(title, ignoreCase = true) }
        description = MarkdownDescription.Builder()
            .info(type?.lowercase()?.replaceFirstChar { it.uppercase() })
            .separator()
            .description(this@MangaDetailDto.description?.let { Jsoup.parseBodyFragment(it).body() })
            .build()
    }
}

@Serializable
class MetadataDto(
    val alternateTitles: List<String> = emptyList(),
    val genre: List<NamedDto> = emptyList(),
    val author: List<NamedDto> = emptyList(),
    val artist: List<NamedDto> = emptyList(),
    val score: Double? = null,
)

@Serializable
class NamedDto(
    val name: String,
)

@Serializable
class ChapterListDto(
    val chapters: List<ChapterDto>,
)

@Serializable
class ChapterDto(
    private val number: Float,
    private val createdAt: String? = null,
) {
    // the site's chapter titles repeat the manga title in mixed casing, so the name is built from the number
    fun toSChapter(mangaSlug: String) = SChapter.create().apply {
        val chapterNumber = this@ChapterDto.number.toString().removeSuffix(".0")
        url = "/manga/$mangaSlug/chapter-$chapterNumber"
        name = "Chapter $chapterNumber"
        this.chapterNumber = this@ChapterDto.number
        dateUpload = Instant.tryParse(createdAt)
    }
}

@Serializable
class ChapterPagesDto(
    private val medias: List<MediaDto>,
) {
    fun toPageList() = medias.sortedBy { it.pageNumber }.mapIndexed { index, media ->
        Page(index, imageUrl = media.filePath)
    }
}

@Serializable
class MediaDto(
    val filePath: String,
    val pageNumber: Int,
)

@Serializable
class GenreListDto(
    val allGenres: List<GenreDto>,
)

@Serializable
class GenreDto(
    val id: String,
    val name: String,
)
