package eu.kanade.tachiyomi.extension.vi.seikowo

import keiyoushi.source.model.SManga
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

@Serializable
class FeedResponseDto(
    val feed: FeedContainerDto,
)

@Serializable
class FeedContainerDto(
    val entry: List<FeedEntryDto>?,
    @SerialName("openSearch\$totalResults")
    val totalResults: ValueContainerDto?,
)

@Serializable
class FeedEntryDto(
    val id: ValueContainerDto?,
    val title: ValueContainerDto?,
    val content: FeedContentDto?,
    val updated: ValueContainerDto?,
    val published: ValueContainerDto?,
    val link: List<FeedLinkDto>?,
    val category: List<FeedCategoryDto>?,
    @SerialName("media\$thumbnail")
    val thumbnail: FeedThumbnailDto?,
    @SerialName("thr\$total")
    val commentsCount: ValueContainerDto?,
)

@Serializable
class FeedContentDto(
    @SerialName("\$t")
    val value: String?,
)

@Serializable
class FeedLinkDto(
    val rel: String?,
    val href: String?,
)

@Serializable
class FeedCategoryDto(
    val term: String?,
)

@Serializable
class FeedThumbnailDto(
    val url: String?,
)

@Serializable
class ValueContainerDto(
    @SerialName("\$t")
    val value: String?,
)

@Serializable
class FeedEntryResponseDto(
    val entry: FeedEntryDto,
)

@Serializable
class SeriesMetadataDto(
    @SerialName("series_id")
    val seriesId: String?,
    val title: String,
    val author: String?,
    val artist: String?,
    val status: String?,
    val description: String?,
    val coverImage: String?,
    val tags: List<String>?,
    val alternativeTitles: List<String>?,
    val chapters: List<SeriesChapterDto>?,
)

@Serializable
class SeriesChapterDto(
    val id: String?,
    val number: Double?,
    val chapterNum: Double?,
    val volume: Int?,
    val title: String?,
    val chapterTitle: String?,
    val createdAt: String?,
    val updatedAt: String?,
)

@Serializable
class WorkerListRequestDto(
    val action: String,
    val labels: List<String>,
    val maxResults: Int,
    val fetchFields: String,
    val blogId: String,
)

@Serializable
class WorkerGetRequestDto(
    val action: String,
    val id: String,
    val fetchFields: String,
    val blogId: String,
)

@Serializable
class WorkerListResponseDto(
    val items: List<WorkerPostDto>?,
)

@Serializable
class WorkerPostDto(
    val id: String?,
    val content: String?,
)

@Serializable
class NodeChapterDto(
    val id: String?,
    val number: Double?,
    val chapterNum: Double?,
    val images: List<NodeImageDto>?,
)

@Serializable
class NodeImageDto(
    val id: String?,
    val dataUrl: String?,
)

@Serializable
class NodeChapterContainerDto(
    val chapters: List<NodeChapterDto>?,
)

class ChapterItem(
    val number: Double,
    val volume: Int?,
    val title: String?,
    val updatedAt: String?,
)

class CatalogueEntry(
    val postId: String,
    val title: String,
    val url: String,
    val thumbnailUrl: String?,
    val updatedAt: Long,
    val publishedAt: Long,
    val commentsCount: Int,
    val statusTerm: String?,
    val genres: Set<String>,
) {
    fun toSManga(): SManga = SManga(
        url = url,
        title = title,
        thumbnailUrl = thumbnailUrl,
        memo = buildJsonObject { put("postId", JsonPrimitive(postId)) },
    )
}
