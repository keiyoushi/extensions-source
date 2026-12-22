package eu.kanade.tachiyomi.extension.en.mangademon

import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import org.jsoup.nodes.Entities
import kotlin.time.Instant

@Serializable
class CommentFeed(
    private val key: String,
    private val label: String,
    private val scopes: List<String>,
    private val lazyReplies: Boolean,
)

@Serializable
class CommentRequest(
    val manga: Entry,
    val chapter: Entry?,
    val cursor: String?,
    val parent: String?,
) {
    @Serializable
    class Entry(val url: String)
}

@Serializable
class CommentPage(
    private val comments: List<Comment>,
    private val hasNextPage: Boolean,
    private val nextCursor: String?,
    private val total: Int?,
)

@Serializable
class Comment(
    private val id: String,
    private val body: String,
    private val author: String,
    private val avatarUrl: String?,
    private val postedAt: Long,
    private val likes: Int,
    private val replyCount: Int,
    private val pinned: Boolean,
    private val deleted: Boolean,
)

@Serializable
class DiscussionDto(
    private val items: List<ItemDto>,
    private val threads: Int,
    @SerialName("next_offset") private val nextOffset: Int,
    @SerialName("has_more") private val hasMore: Boolean,
) {
    fun toCommentPage(baseUrl: String) = CommentPage(
        comments = items.map { it.toComment(baseUrl) },
        hasNextPage = hasMore,
        nextCursor = nextOffset.toString().takeIf { hasMore },
        total = threads,
    )
}

@Serializable
class ItemDto(
    private val id: Long,
    private val username: String?,
    private val avatar: String?,
    private val content: String?,
    @SerialName("created_at") private val createdAt: String?,
    private val likes: Int,
    @SerialName("reply_count") private val replyCount: Int,
    private val pinned: Boolean,
    private val deleted: Boolean,
) {
    fun toComment(baseUrl: String) = Comment(
        id = id.toString(),
        body = toHtml(baseUrl),
        author = username ?: "Reader",
        avatarUrl = avatar?.ifBlank { null }?.let { "$baseUrl/${it.removePrefix("/")}" },
        postedAt = Instant.tryParse(createdAt),
        likes = likes,
        replyCount = replyCount,
        pinned = pinned,
        deleted = deleted,
    )

    // The site stores its own small markup and turns it into HTML in the browser
    private fun toHtml(baseUrl: String) = Entities.escape(content.orEmpty())
        .replace(IMAGE_REGEX) {
            val url = it.groupValues[1]
            "<img src=\"${if (url.startsWith("/")) baseUrl + url else url}\">"
        }
        .replace(SPOILER_REGEX, "<span class=\"spoiler\">$1$2</span>")
        .replace(BOLD_REGEX, "<b>$1</b>")
        .replace("\n", "<br>")
}

private val IMAGE_REGEX = Regex("""!\[(?:photo|gif)]\(([^)\s]+)\)""", RegexOption.IGNORE_CASE)
private val SPOILER_REGEX = Regex("""\|\|([\s\S]*?)\|\||&gt;!([\s\S]*?)!&lt;""")
private val BOLD_REGEX = Regex("""\*\*([^*]+)\*\*""")
