package eu.kanade.tachiyomi.extension.th.oremanga

import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import kotlinx.serialization.Serializable

@Serializable
class SeriesListDto(
    val items: List<SeriesItemDto>,
    val hasMore: Boolean,
)

@Serializable
class SearchDto(
    val hits: List<SeriesItemDto>,
    val hasMore: Boolean,
)

@Serializable
class SeriesItemDto(
    private val slug: String,
    private val titleTh: String,
    private val cover: String?,
) {
    fun toSManga() = SManga.create().apply {
        url = "/manga/$slug"
        title = titleTh
        thumbnailUrl = cover
    }
}

@Serializable
class SeriesDto(
    val slug: String,
    private val titleTh: String,
    private val titleEn: String?,
    private val titleOriginal: String?,
    private val type: String,
    private val status: String,
    private val cover: String?,
    private val synopsis: String?,
    private val genres: List<GenreDto>,
    val chapters: List<ChapterDto>,
) {
    fun toSManga() = SManga.create().apply {
        url = "/manga/$slug"
        title = titleTh
        thumbnailUrl = cover
        genres = (this@SeriesDto.genres.map { it.name } + type.replaceFirstChar(Char::uppercase)).distinct()
        originalLanguage = when (type.lowercase()) {
            "manga" -> "ja"
            "manhwa" -> "ko"
            "manhua" -> "zh"
            else -> null
        }
        status = when (this@SeriesDto.status) {
            "ongoing" -> SManga.Status.ONGOING
            "completed" -> SManga.Status.COMPLETED
            else -> SManga.Status.UNKNOWN
        }
        altTitles = listOfNotNull(titleEn, titleOriginal).filter { it != titleTh }
        description = MarkdownDescription.Builder()
            .description(synopsis)
            .build()
    }
}

@Serializable
class GenreDto(
    val slug: String,
    val name: String,
)

@Serializable
class ChapterDto(
    val number: String,
    val title: String?,
    val publishedAt: String?,
)

@Serializable
class ChapterPagesDto(
    val pages: List<PageDto>,
)

@Serializable
class PageDto(
    val src: String,
    val puzzle: PuzzleDto?,
)

// Each tile is [srcX, srcY, destX, destY], tw x th.
@Serializable
class PuzzleDto(
    val tw: Int,
    val th: Int,
    val tiles: List<List<Int>>,
)
