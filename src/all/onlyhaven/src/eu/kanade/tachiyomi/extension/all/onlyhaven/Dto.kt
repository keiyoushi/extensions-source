package eu.kanade.tachiyomi.extension.all.onlyhaven

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

const val MEMO_SERVICE = "service"
const val MEMO_CREATOR = "creator"

const val IMG_URL = "https://img.cum.st"
const val CDN_URL = "https://cdn.cum.st"

private const val CHAPTER_NAME_LENGTH = 100

private val WHITESPACE = Regex("""\s+""")
private val DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.ROOT)

fun avatarUrl(service: String, id: String) = "$IMG_URL/creator/$service/$id/avatar.webp"

fun headerUrl(service: String, id: String) = "$IMG_URL/creator/$service/$id/header.webp"

@Serializable
class CreatorsPage(
    val total: Int,
    val creators: List<CreatorRow>,
)

@Serializable
class CreatorRow(
    val id: String,
    val name: String,
    val service: String,
    private val displayName: String?,
) {
    fun toSManga() = SManga(
        url = id,
        title = displayName ?: name,
        thumbnailUrl = avatarUrl(service, id),
        memo = buildJsonObject { put(MEMO_SERVICE, service) },
    )
}

@Serializable
class CreatorProfile(
    private val id: String,
    private val name: String,
    private val service: String,
    private val displayName: String?,
    private val updated: Long = 0,
    private val contentUpdated: Long = 0,
    private val bookmarked: Long = 0,
    private val postCount: Int?,
    private val videoCount: Int?,
    private val imageCount: Int?,
    private val gender: String?,
    private val communityTags: List<CommunityTag> = emptyList(),
) {
    fun toSManga() = SManga(
        url = id,
        title = displayName ?: name,
        author = name,
        thumbnailUrl = avatarUrl(service, id),
        banner = headerUrl(service, id),
        genres = communityTags.map { it.label },
        description = MarkdownDescription.Builder()
            .info(serviceLabel(service), gender?.replace('_', ' '))
            .build(),
        extraInfo = listOf(
            SManga.ExtraInfo("Posts", postCount?.toString()),
            SManga.ExtraInfo("Media", mediaSummary()),
            SManga.ExtraInfo("Last updated", (contentUpdated.takeIf { it > 0 } ?: updated).toDate()),
        ),
        stats = SManga.Stats(followers = bookmarked.takeIf { it > 0 }),
        memo = buildJsonObject { put(MEMO_SERVICE, service) },
    )

    private fun mediaSummary(): String? = listOfNotNull(
        imageCount?.takeIf { it > 0 }?.let { "$it images" },
        videoCount?.takeIf { it > 0 }?.let { "$it videos" },
    ).joinToString(" · ").takeIf { it.isNotEmpty() }
}

@Serializable
class CommunityTag(val label: String)

@Serializable
class CreatorPostsPage(val posts: List<PostListItem>)

@Serializable
class PostListItem(
    val id: String,
    private val title: String?,
    private val captionText: String?,
    private val published: Long = 0,
    private val attachments: List<PostAttachment> = emptyList(),
) {
    fun hasImageAttachments(): Boolean = attachments.any { it.isImage() }

    fun toSChapter(service: String, creatorId: String) = SChapter(
        url = id,
        name = title?.takeIf { it.isNotBlank() }
            ?: captionText?.toChapterName()?.takeIf { it.isNotEmpty() }
            ?: "Post $id",
        dateUpload = published * 1000,
        memo = buildJsonObject {
            put(MEMO_SERVICE, service)
            put(MEMO_CREATOR, creatorId)
        },
    )
}

@Serializable
class PostDetail(private val attachments: List<PostAttachment> = emptyList()) {
    fun toImageUrls(): List<String> = attachments.mapNotNull { it.toImageUrl() }
}

@Serializable
class PostAttachment(
    private val sha256: String,
    private val kind: String,
    private val mimeType: String = "",
    private val variants: List<Variant>?,
) {
    fun isImage(): Boolean = kind == "image" || kind == "gif"

    fun toImageUrl(): String? {
        if (!isImage()) return null
        val name = variants?.firstOrNull()?.name ?: "original.${mimeType.substringAfter('/').substringBefore(';').let { if (it == "jpeg") "jpg" else it }}"
        return "$CDN_URL/media/$sha256/$name"
    }
}

@Serializable
class Variant(val name: String)

private fun String.toChapterName(): String = trim().replace(WHITESPACE, " ").take(CHAPTER_NAME_LENGTH)

private fun Long.toDate(): String? = takeIf { it > 0 }
    ?.let { Instant.ofEpochSecond(it).atZone(ZoneOffset.UTC).format(DATE_FORMAT) }
