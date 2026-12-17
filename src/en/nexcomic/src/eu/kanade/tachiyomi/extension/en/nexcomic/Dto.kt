package eu.kanade.tachiyomi.extension.en.nexcomic

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import kotlinx.serialization.Serializable

@Serializable
class SeriesListDto(
    val data: List<SeriesDto>,
)

@Serializable
class PopularDto(
    val data: List<PopularEntryDto>,
)

@Serializable
class PopularEntryDto(
    val slug: String,
)

@Serializable
class CatalogDto(
    val series: List<SeriesDto>,
    val chapters: List<ChapterDto>,
)

@Serializable
class SeriesDto(
    val slug: String,
    val title: String,
    val type: String? = null,
    val status: String? = null,
    private val description: String? = null,
    val alternativeTitles: List<String> = emptyList(),
    val genres: List<String> = emptyList(),
    private val tags: List<String> = emptyList(),
    private val authors: List<String> = emptyList(),
    private val artists: List<String> = emptyList(),
    private val avatar: AssetDto? = null,
) {
    fun toSManga(baseUrl: String) = SManga.create().apply {
        url = slug
        title = this@SeriesDto.title
        thumbnailUrl = avatar?.let { baseUrl + it.url }
        author = authors.joinToString().ifEmpty { null }
        artist = artists.joinToString().ifEmpty { null }
        genres = (listOfNotNull(type) + this@SeriesDto.genres + tags).distinct()
        originalLanguage = when (type?.lowercase()) {
            "manga" -> "ja"
            "manhwa" -> "ko"
            "manhua" -> "zh"
            else -> null
        }
        status = when (this@SeriesDto.status?.lowercase()) {
            "ongoing" -> SManga.Status.ONGOING
            "completed" -> SManga.Status.COMPLETED
            "hiatus" -> SManga.Status.ON_HIATUS
            "cancelled" -> SManga.Status.CANCELLED
            "dropped" -> SManga.Status.DROPPED
            else -> SManga.Status.UNKNOWN
        }
        description = this@SeriesDto.description?.trim()
        altTitles = alternativeTitles
    }
}

@Serializable
class AssetDto(
    val url: String,
)

@Serializable
class ChapterDto(
    private val id: String,
    val seriesSlug: String,
    private val chapterNumber: Float,
    private val title: String? = null,
    val locked: Boolean = false,
    private val publishedAt: Long? = null,
) {
    fun toSChapter() = SChapter.create().apply {
        url = "$seriesSlug/${id.substringAfter(':')}"
        name = buildString {
            append("Chapter ", this@ChapterDto.chapterNumber.toString().removeSuffix(".0"))
            title?.takeIf { it.isNotBlank() }?.let { append(" - ", it) }
        }
        chapterNumber = this@ChapterDto.chapterNumber
        dateUpload = publishedAt ?: 0L
    }
}

@Serializable
class ChapterPagesDto(
    val pages: List<PageDto>,
)

@Serializable
class PageDto(
    val pageNumber: Int,
    val url: String,
)
