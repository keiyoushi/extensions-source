package eu.kanade.tachiyomi.extension.en.mangakakalot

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
) {
    @Serializable
    class Entry(val url: String, val title: String)
}

@Serializable
class CommentPage(
    private val comments: List<Comment>,
    private val hasNextPage: Boolean,
    private val total: Int,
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
    private val dislikes: Int,
    private val replyCount: Int,
    private val replies: List<Comment>,
)

@Serializable
class CommentsDto(
    private val comments: List<CommentDto>,
    private val count: Int,
    @SerialName("has_more") private val hasMore: Boolean,
) {
    fun toCommentPage() = CommentPage(comments.map { it.toComment() }, hasMore, count)
}

@Serializable
class CommentDto(
    private val id: Long,
    private val content: String,
    @SerialName("created_at") private val createdAt: String?,
    private val commenter: CommenterDto,
    @SerialName("like_count") private val likeCount: Int,
    @SerialName("dislike_count") private val dislikeCount: Int,
    private val children: List<CommentDto>,
) {
    @Serializable
    class CommenterDto(
        val name: String,
        val avatar: String?,
        @SerialName("is_admin") val isAdmin: Boolean,
    )

    fun toComment(): Comment = Comment(
        id = id.toString(),
        body = content,
        author = commenter.name,
        avatarUrl = commenter.avatar,
        badge = "Admin".takeIf { commenter.isAdmin },
        postedAt = Instant.tryParse(createdAt),
        likes = likeCount,
        dislikes = dislikeCount,
        replyCount = children.size,
        replies = children.map { it.toComment() },
    )
}
