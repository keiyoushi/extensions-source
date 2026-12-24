package eu.kanade.tachiyomi.extension.zh.manmanapp

import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.string
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

@Serializable
class ApiResponse<T>(
    private val code: Int,
    private val msg: String,
    private val data: T?,
) {
    fun getOrThrow(): T = data ?: error(msg)

    // A list without an entry comes as an error
    fun getOrNull(): T? = if (code in EMPTY_LIST_CODES) null else getOrThrow()
}

private val EMPTY_LIST_CODES = setOf(12002, 12004, 41001)

@Serializable
class CatalogueDto(
    @SerialName("works") val mangas: List<MangaDto>,
)

@Serializable
class CategoriesDto(
    @SerialName("cate_list") val categories: List<CategoryDto>,
)

@Serializable
class CategoryDto(
    val id: Int,
    val name: String,
)

@Serializable
class SearchDto(
    @SerialName("search") val mangas: List<MangaDto>,
)

@Serializable
class MangaDto(
    val id: Int,
    private val title: String,
    @SerialName("vertical_image_url") val thumbnailUrl: String,
    private val publish: Int?,
) {
    val isRemoved get() = publish == 0

    fun toSManga() = SManga(url = id.toString(), title = title, thumbnailUrl = thumbnailUrl)
}

@Serializable
class DetailsDto(
    private val title: String,
    @SerialName("cover_image_url") private val banner: String,
    private val author: AuthorDto,
    private val status: Int,
    private val description: String,
    @SerialName("cate") private val categories: JsonElement,
    @SerialName("tag") private val tags: JsonElement,
    private val reads: Long,
    private val likes: Long,
    private val favorites: Long,
    @SerialName("first_words_num") val firstChapterId: String,
    @SerialName("recommend_works") private val recommendedMangas: List<MangaDto>,
    @SerialName("same_tag_works") private val similarMangas: List<MangaDto>,
) {
    val relatedMangas get() = (recommendedMangas + similarMangas).filterNot { it.isRemoved }.distinctBy { it.id }

    fun toSManga(id: String, thumbnailUrl: String?) = SManga(
        url = id,
        title = title,
        thumbnailUrl = thumbnailUrl,
        banner = banner,
        author = author.nickname,
        status = when (status) {
            2 -> SManga.Status.ONGOING
            3 -> SManga.Status.COMPLETED
            4 -> SManga.Status.ON_HIATUS
            else -> SManga.Status.UNKNOWN
        },
        description = MarkdownDescription.Builder().description(description).build(),
        genres = (categories.names() + tags.names()).distinct(),
        stats = SManga.Stats(views = reads, likes = likes, followers = favorites),
        readingMode = SManga.ReadingMode.LongStrip,
    )

    // An object, or an empty array
    private fun JsonElement.names() = (this as? JsonObject)?.values.orEmpty().map { it.string.trim() }
}

@Serializable
class AuthorDto(
    val nickname: String,
)

private val UNNUMBERED_TITLE_REGEX = Regex("""^[^\d第]+\d""")

@Serializable
class ChapterDto(
    private val id: Int,
    private val title: String,
    @SerialName("publish_time") private val publishTime: Long,
    @SerialName("cover_image_url") private val thumbnailUrl: String,
    private val likes: Long,
    @SerialName("is_read") private val isRead: Int,
    @SerialName("wait_status") private val waitStatus: Int,
) {
    fun toSChapter(): SChapter {
        val isOpen = isRead == 1
        return SChapter(
            url = id.toString(),
            name = title,
            // The number in the title of an extra or an announcement isn't a chapter number
            number = if (UNNUMBERED_TITLE_REGEX.containsMatchIn(title)) null else Double.NaN,
            dateUpload = publishTime * 1000,
            thumbnail = SChapter.Thumbnail(thumbnailUrl, 12.0 / 7),
            contentAccess = if (isOpen) SChapter.ContentAccess.Open else SChapter.ContentAccess.Locked,
            note = "免费解锁".takeIf { waitStatus == 1 },
            stats = SChapter.Stats(likes = likes),
            memo = buildJsonObject { put("isOpen", isOpen) },
        )
    }
}

@Serializable
class ChapterDetailsDto(
    @SerialName("works") val manga: MangaDto,
    @SerialName("is_read") private val isRead: Int,
    private val content: List<ImageDto>,
) {
    // A locked chapter comes with its first pages only
    fun toPageList(): List<Page> = if (isRead == 1) content.mapIndexed { index, image -> Page(index, imageUrl = image.originalUrl) } else emptyList()
}

@Serializable
class ImageDto(
    @SerialName("u") private val url: String,
) {
    val originalUrl get() = url.removeSuffix("-cs1080")
}
