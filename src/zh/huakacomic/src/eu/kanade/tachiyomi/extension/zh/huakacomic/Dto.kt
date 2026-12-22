package eu.kanade.tachiyomi.extension.zh.huakacomic

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParse
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.time.Instant

@Serializable
class ApiResponse<T>(val data: T)

@Serializable
class ComicListDto(
    val comics: List<ComicDto>,
    val nextPageToken: String?,
)

@Serializable
class ComicDetailsDto(
    val comic: ComicDto,
    val creator: CreatorDto?,
)

@Serializable
class CreatorDto(val displayName: String)

@Serializable
class ComicDto(
    val id: String,
    val huaCode: String,
    private val title: String,
    private val authors: List<String>,
    private val description: String?,
    private val translationTeams: List<String>,
    private val categories: List<String>,
    private val tags: List<String>,
    private val languages: List<String> = emptyList(),
    private val finished: Boolean,
    private val totalReads: Int?,
    private val totalLikes: Int?,
    private val totalBookmarks: Int?,
    private val thumbnailUrl: String?,
) {
    fun toSManga(creator: CreatorDto? = null) = SManga(
        url = huaCode,
        title = title,
        // `_thumb` is the small rendition; `_read` the full-size cover
        thumbnailUrl = thumbnailUrl?.replace("_thumb.", "_read."),
        author = authors.joinToString().ifEmpty { null },
        description = MarkdownDescription.Builder()
            .info(
                totalReads?.let { "$it 阅读" },
                totalLikes?.let { "$it 点赞" },
                totalBookmarks?.let { "$it 收藏" },
            )
            .description(description)
            .field("语言", languages.map { LANGUAGES[it] ?: it })
            .build(),
        extraInfo = listOf(
            SManga.ExtraInfo("花号", huaCode),
            SManga.ExtraInfo("汉化组", translationTeams),
            SManga.ExtraInfo("骑士", creator?.displayName),
        ),
        genres = (categories + tags).distinct(),
        status = if (finished) SManga.Status.COMPLETED else SManga.Status.ONGOING,
        memo = buildJsonObject { put("id", id) },
    )
}

@Serializable
class RelatedListDto(val comics: List<ComicDto>)

@Serializable
class CategoryListDto(val categories: List<CategoryDto>)

@Serializable
class CategoryDto(val title: String)

@Serializable
class EpisodeListDto(
    val episodes: List<EpisodeDto>,
    val nextPageToken: String?,
)

@Serializable
class EpisodeDto(
    private val id: String,
    private val comicId: String,
    private val title: String,
    private val createdAt: String?,
) {
    fun toSChapter() = SChapter(
        url = id,
        name = title,
        dateUpload = Instant.tryParse(createdAt),
        memo = buildJsonObject { put("comicId", comicId) },
    )
}

@Serializable
class PageListDto(
    val pages: List<PageDto>,
    val nextPageToken: String?,
)

@Serializable
class PageDto(val mediaUrl: String)
