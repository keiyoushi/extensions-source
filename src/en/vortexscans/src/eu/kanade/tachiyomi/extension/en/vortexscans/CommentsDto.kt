package eu.kanade.tachiyomi.extension.en.vortexscans

import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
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
    val page: Int,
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
    private val badge: String?,
    private val postedAt: Long,
    private val likes: Int,
    private val replyCount: Int,
    private val pinned: Boolean,
)

@Serializable
class CommentsDto(
    private val items: List<CommentDto>,
    private val page: Int,
    private val pageSize: Int,
    private val total: Int,
) {
    fun toCommentPage() = CommentPage(
        comments = items.map { it.toComment() },
        hasNextPage = page * pageSize < total,
        nextCursor = null,
        total = total,
    )
}

@Serializable
class RepliesDto(
    private val items: List<CommentDto>,
    private val nextCursor: Long?,
) {
    fun toCommentPage() = CommentPage(
        comments = items.map { it.toComment() },
        hasNextPage = nextCursor != null,
        nextCursor = nextCursor?.toString(),
        total = null,
    )
}

@Serializable
class CommentDto(
    private val id: Long,
    private val content: String,
    private val createdAt: String?,
    private val isPinned: Boolean = false,
    private val user: UserDto?,
    private val images: List<ImageDto> = emptyList(),
    private val reactions: ReactionsDto,
    private val replyCount: Int = 0,
) {
    @Serializable
    class UserDto(val name: String?, val image: String?, val role: String?)

    @Serializable
    class ImageDto(val url: String)

    @Serializable
    class ReactionsDto(val counts: CountsDto)

    @Serializable
    class CountsDto(@SerialName("LIKE") val like: Int = 0)

    // Older comments carry their picture as a tag in the text, newer ones list it apart
    fun toComment() = Comment(
        id = id.toString(),
        body = content.replace("\n", "<br>") + images.joinToString("") { "<br><img src=\"${it.url}\">" },
        author = user?.name.orEmpty(),
        avatarUrl = user?.image,
        badge = "Admin".takeIf { user?.role == "ADMINISTRATOR" },
        postedAt = Instant.tryParse(createdAt),
        likes = reactions.counts.like,
        replyCount = replyCount,
        pinned = isPinned,
    )
}
