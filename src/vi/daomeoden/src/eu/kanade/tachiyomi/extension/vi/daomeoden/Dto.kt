package eu.kanade.tachiyomi.extension.vi.daomeoden

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.comicTypeLanguage
import keiyoushi.utils.escapeMarkdown
import keiyoushi.utils.tryParseDateTime
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import org.jsoup.Jsoup
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val chapterDateFormat = DateTimeFormatter.ofPattern("dd.MM.yyyy - HH:mm", Locale.ROOT)
private val chapterDateZone = ZoneId.of("Asia/Ho_Chi_Minh")

@Serializable
class SearchResponse(
    val data: List<BookDto> = emptyList(),
    val pagination: PaginationDto = PaginationDto(),
)

@Serializable
class PaginationDto(
    val page: Int = 1,
    val limit: Int = 0,
    val total: Int = 0,
    @SerialName("total_pages") val totalPages: Int = 0,
    @SerialName("has_next") val hasNext: Boolean = false,
)

@Serializable
class ImagesDto(
    val cover: String?,
    @SerialName("cover_url") val coverUrl: String?,
)

@Serializable
class NamedDto(
    val id: Int = 0,
    val name: String = "",
    val slug: String = "",
)

@Serializable
class BookDto(
    val id: Int = 0,
    val name: String = "",
    val title: String = "",
    val slug: String = "",
    val url: String = "",
    val status: String?,
    @SerialName("is_adult") val isAdult: Boolean = false,
    val images: ImagesDto?,
) {
    fun toSManga(): SManga = SManga(
        url = url,
        title = name.ifEmpty { title },
        thumbnailUrl = images?.coverUrl,
        status = parseStatus(status),
    )
}

@Serializable
class MangaDetailResponse(
    val data: MangaDetailDto,
)

@Serializable
class MangaDetailDto(
    val id: Int = 0,
    val name: String = "",
    val title: String = "",
    val url: String = "",
    val description: String?,
    val status: NamedDto?,
    val author: String?,
    val images: ImagesDto?,
    val categories: List<NamedDto> = emptyList(),
    val tags: List<NamedDto> = emptyList(),
    val authors: List<NamedDto> = emptyList(),
    @SerialName("is_adult") val isAdult: Boolean = false,
    val statics: StaticsDto?,
    val views: Long?,
    val bookmarks: Long?,
    val recommendations: JsonElement = JsonNull,
) {
    fun toSManga(mangaUrl: String): SManga {
        val authorName = authors.map { it.name.trim() }
            .filter { it.isNotEmpty() }
            .takeIf { it.isNotEmpty() }
            ?.joinToString()
            ?: this@MangaDetailDto.author?.takeIf { it.isNotBlank() && it != "Đang cập nhật" }
        return SManga(
            url = mangaUrl,
            title = name.ifEmpty { this@MangaDetailDto.title },
            description = this@MangaDetailDto.description
                ?.let { Jsoup.parseBodyFragment(it).wholeText() }
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?.escapeMarkdown(),
            thumbnailUrl = images?.coverUrl,
            author = authorName,
            status = parseStatus(this@MangaDetailDto.status?.name),
            genres = (categories + tags).map { it.name }.distinct(),
            originalLanguage = (categories + tags).firstNotNullOfOrNull { comicTypeLanguage(it.name) },
            contentRating = if (isAdult) SManga.ContentRating.Adults else null,
            stats = SManga.Stats(views = statics?.viewsAll ?: this@MangaDetailDto.views, followers = bookmarks),
        )
    }
}

@Serializable
class StaticsDto(
    @SerialName("views_all") val viewsAll: Long?,
)

@Serializable
class ChapterListResponse(
    val data: List<ChapterDto> = emptyList(),
)

@Serializable
class ChapterDto(
    val id: Int = 0,
    @SerialName("manga_id") val mangaId: Int = 0,
    val number: Double = 0.0,
    val title: String = "",
    @SerialName("updated_at") val updatedAt: String?,
    val url: String = "",
    val views: Long?,
) {
    fun toSChapter(): SChapter = SChapter(
        url = url,
        name = title.ifEmpty { "Chapter $number" },
        number = number,
        dateUpload = chapterDateFormat.tryParseDateTime(updatedAt, chapterDateZone),
        stats = SChapter.Stats(views = views),
    )
}

@Serializable
class ChapterDetailResponse(
    val data: ChapterDetailDto = ChapterDetailDto(),
)

@Serializable
class ChapterDetailDto(
    val id: Int = 0,
    val url: String = "",
    val images: List<String> = emptyList(),
)

@Serializable
class FiltersResponse(
    val data: FilterDataDto = FilterDataDto(),
)

@Serializable
class FilterDataDto(
    val categories: List<FilterOptionDto> = emptyList(),
    val tags: List<FilterOptionDto> = emptyList(),
)

@Serializable
class FilterOptionDto(
    val id: Int = 0,
    val name: String,
    val slug: String,
)

private fun parseStatus(statusText: String?): SManga.Status = when (statusText?.trim()?.lowercase()) {
    "ongoing", "đang ra" -> SManga.Status.ONGOING
    "completed", "hoàn thành", "full" -> SManga.Status.COMPLETED
    "hiatus", "tạm ngưng" -> SManga.Status.ON_HIATUS
    "cancelled" -> SManga.Status.CANCELLED
    "dropped", "drop" -> SManga.Status.DROPPED
    else -> SManga.Status.UNKNOWN
}
