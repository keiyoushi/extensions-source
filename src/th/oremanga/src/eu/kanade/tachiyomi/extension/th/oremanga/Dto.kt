package eu.kanade.tachiyomi.extension.th.oremanga

import keiyoushi.source.model.SManga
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
    val titleTh: String,
    val titleEn: String?,
    val titleOriginal: String?,
    val type: String,
    val status: String,
    val cover: String?,
    val synopsis: String?,
    val genres: List<GenreDto>,
    val chapters: List<ChapterDto>,
)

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
