package eu.kanade.tachiyomi.extension.zh.xipimanhua

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlin.time.Instant

@Serializable
class ApiResponse<T>(
    val message: String?,
    val data: T?,
)

@Serializable
class MangaListDto(
    val items: List<MangaListItemDto>,
    val page: Int,
    @SerialName("total_pages") val totalPages: Int,
)

@Serializable
class MangaListItemDto(
    private val mid: String,
    private val title: String,
    @SerialName("vertical_image_url") private val cover: String?,
) {
    fun toSManga() = mangaOf(mid, title, cover)
}

@Serializable
class SearchDto(
    val data: List<SearchItemDto>,
    val page: Int,
    @SerialName("total_pages") val totalPages: Int,
)

@Serializable
class SearchItemDto(
    private val id: String,
    private val title: String,
    @SerialName("vertical_image_url") private val cover: String?,
) {
    fun toSManga() = mangaOf(id, title, cover)
}

// Listings give the works path ("<mid>-<slug>"); only the mid identifies the series
private fun mangaOf(worksPath: String, title: String, cover: String?) = SManga(
    url = worksPath.substringBefore('-'),
    title = title.trim(),
    thumbnailUrl = cover?.let { COVER_URL + it },
)

@Serializable
class MangaDto(
    private val title: String,
    private val description: String?,
    private val authors: List<NameDto> = emptyList(),
    private val categories: List<NameDto> = emptyList(),
    private val genres: List<NameDto> = emptyList(),
    private val tags: List<NameDto> = emptyList(),
    @SerialName("alt_titles") private val altTitles: List<String> = emptyList(),
    private val status: String?,
    @SerialName("vertical_image_url") private val cover: String?,
) {
    fun toSManga(mid: String) = SManga(
        url = mid,
        title = title.trim(),
        description = MarkdownDescription.Builder()
            .description(description)
            .altTitles(altTitles.filter { it.trim() != title.trim() }, "別名")
            .build(),
        author = authors.joinToString { it.name.trim() }.ifEmpty { null },
        genre = (categories + genres + tags).map { it.name.trim() }.distinct().joinToString().ifEmpty { null },
        status = when (status) {
            "ongoing" -> SManga.Status.ONGOING
            "completed" -> SManga.Status.COMPLETED
            "hiatus" -> SManga.Status.ON_HIATUS
            else -> SManga.Status.UNKNOWN
        },
        thumbnailUrl = cover?.let { COVER_URL + it },
        initialized = true,
    )
}

@Serializable
class NameDto(val name: String)

@Serializable
class ChapterListDto(
    val items: List<ChapterDto>,
    @SerialName("total_pages") val totalPages: Int,
)

@Serializable
class ChapterDto(
    private val hid: String,
    private val title: String,
    @SerialName("updated_at") private val updatedAt: String?,
) {
    fun toSChapter() = SChapter(
        url = hid,
        name = title,
        dateUpload = Instant.tryParse(updatedAt),
    )
}

@Serializable
class ChapterPagesDto(
    val images: JsonElement,
    @SerialName("order_id") val orderId: Long,
    val sid: Long,
    val line: Int,
)

private const val COVER_URL = "https://cover.s3imgs.top"
