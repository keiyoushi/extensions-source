package eu.kanade.tachiyomi.extension.vi.sinhsieusao

import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.comicTypeLanguage
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.time.Instant

@Serializable
class WorksResponse(
    val meta: WorksMeta,
    val items: List<WorkDto>?,
)

@Serializable
class WorksMeta(
    val pagy: Pagy,
)

@Serializable
class TopWorksResponse(
    val items: List<WorkDto>?,
)

@Serializable
class Pagy(
    val page: Int,
    val pages: Int,
)

@Serializable
class WorkDto(
    val id: Int,
    val kind: String,
    private val name: String,
    @SerialName("author_name") private val authorName: String?,
    private val description: String?,
    @SerialName("cover_url") private val coverUrl: String?,
    @SerialName("horizontal_cover_url") private val horizontalCoverUrl: String?,
    private val names: List<WorkNameDto>?,
    private val status: String?,
    private val tags: List<WorkTagDto>?,
    private val metadata: MetadataDto?,
    @SerialName("views_count") private val viewsCount: Long?,
    @SerialName("workable_type") private val workableType: String?,
    @SerialName("workable_id") val workableId: Int?,
) {
    fun toSManga(): SManga {
        val genres = tags?.map { it.name }.orEmpty()
        val status = when {
            this.status == "completed" -> SManga.Status.COMPLETED
            metadata?.chaptersCount != null || metadata?.photosCount != null -> SManga.Status.ONGOING
            else -> SManga.Status.UNKNOWN
        }
        return SManga(
            url = id.toString(),
            title = name,
            altTitles = names.orEmpty()
                .map { it.name.trim() }
                .filter { it.isNotEmpty() && !it.equals(name.trim(), ignoreCase = true) }
                .distinct(),
            thumbnailUrl = coverUrl,
            banner = horizontalCoverUrl?.takeIf { it.isNotBlank() },
            author = authorName,
            status = status,
            originalLanguage = comicTypeLanguage(workableType) ?: genres.firstNotNullOfOrNull { comicTypeLanguage(it) },
            contentRating = SManga.ContentRating.Adults,
            description = MarkdownDescription.Builder()
                .description(description)
                .build(),
            genres = genres,
            stats = SManga.Stats(views = viewsCount),
            extraInfo = listOfNotNull(
                metadata?.chaptersCount?.let { SManga.ExtraInfo("Số chương", it.toString()) },
            ),
            memo = toMemo(),
        )
    }

    fun toMemo(): JsonObject = buildJsonObject {
        put("workId", id)
        put("kind", kind)
        workableId?.let { put("workableId", it) }
    }
}

@Serializable
class MetadataDto(
    @SerialName("chapters_count") val chaptersCount: Int?,
    @SerialName("photos_count") val photosCount: Int?,
)

@Serializable
class WorkNameDto(
    val name: String,
    val primary: Boolean?,
)

@Serializable
class WorkTagDto(
    val name: String,
)

@Serializable
class TagDto(
    val name: String,
    val slug: String,
)

@Serializable
class MangaDto(
    private val chapters: List<ChapterDto>?,
) {
    fun toSChapters(workId: Int): List<SChapter> = chapters.orEmpty()
        .filter { it.processingStatus == null || it.processingStatus == "processed" }
        .sortedByDescending { it.order }
        .map { it.toSChapter(workId) }
}

@Serializable
class ChapterDto(
    val id: Int,
    private val name: String?,
    val number: String,
    val order: Int,
    @SerialName("created_at") private val createdAt: String?,
    @SerialName("processing_status") val processingStatus: String?,
    @SerialName("views_count") private val viewsCount: Long?,
) {
    private val displayName: String
        get() = name?.takeIf { it.isNotBlank() } ?: "Chapter $number"

    fun toSChapter(workId: Int) = SChapter(
        url = "/works/$workId/chapters/$id",
        name = displayName,
        number = number.toDoubleOrNull() ?: Double.NaN,
        dateUpload = Instant.tryParse(createdAt),
        stats = SChapter.Stats(views = viewsCount),
    )
}

@Serializable
class ChapterDetailDto(
    private val pages: List<PageDto>?,
) {
    fun toPages(): List<Page> = pages.orEmpty()
        .sortedBy { it.order }
        .mapIndexed { index, page -> Page(index, imageUrl = page.imageUrl) }
}

@Serializable
class PageDto(
    val order: Int,
    @SerialName("image_url") val imageUrl: String,
)

@Serializable
class TagsResponse(
    val meta: TagsMeta,
    val items: List<TagDto>?,
)

@Serializable
class TagsMeta(
    val pagy: Pagy,
)

@Serializable
class AlbumMeta(
    val photos: AlbumPhotosMeta?,
)

@Serializable
class AlbumPhotosMeta(
    val total: Int,
)

/**
 * One page of the reader: the album and the photos it currently shows.
 */
@Serializable
class AlbumResponse(
    private val id: Int,
    @SerialName("created_at") private val createdAt: String?,
    @SerialName("updated_at") private val updatedAt: String?,
    private val meta: AlbumMeta?,
    private val photos: List<PhotoDto>?,
) {
    val photosTotal: Int get() = meta?.photos?.total ?: photos?.size ?: 0

    val photosList: List<PhotoDto> get() = photos.orEmpty()

    fun toSChapter(workId: Int) = SChapter(
        url = "/works/$workId",
        name = "Oneshot",
        number = 1.0,
        dateUpload = Instant.tryParse(updatedAt).takeIf { it != 0L } ?: Instant.tryParse(createdAt),
        memo = buildJsonObject {
            put("albumId", id)
        },
    )
}

@Serializable
class PhotoDto(
    val order: Int,
    @SerialName("image_url") val imageUrl: String,
)

@Serializable
class GenreItem(
    val name: String,
    val slug: String,
)
