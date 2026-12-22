package eu.kanade.tachiyomi.extension.en.asurascans

import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonPrimitive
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
    val feed: String,
    val manga: Entry,
    val chapter: Entry?,
    val page: Int = 1,
    val parent: String?,
) {
    @Serializable
    class Entry(val url: String)
}

@Serializable
class CommentPage(
    private val comments: List<Comment>,
    private val hasNextPage: Boolean,
    private val total: Int?,
)

@Serializable
class Comment(
    private val id: String,
    private val body: String,
    private val author: String,
    private val avatarUrl: String?,
    private val postedAt: Long,
    private val likes: Int?,
    private val dislikes: Int?,
    private val rating: Rating?,
    private val replyCount: Int,
    private val replies: List<Comment>,
    private val pinned: Boolean,
) {
    @Serializable
    class Rating(private val value: Double, private val maximum: Double)
}

@Serializable
class CommentsMetaDto(
    @SerialName("has_more") val hasMore: Boolean = false,
    val total: Int?,
)

@Serializable
class CommentsDto(
    private val data: List<CommentDto>,
    private val meta: CommentsMetaDto?,
) {
    fun toCommentPage() = CommentPage(data.map { it.toComment() }, meta?.hasMore == true, meta?.total)
}

@Serializable
class CommentDto(
    private val id: JsonPrimitive,
    private val content: String?,
    private val user: UserDto?,
    @SerialName("created_at") private val createdAt: String?,
    private val upvotes: Int?,
    private val downvotes: Int?,
    @SerialName("review_rating") private val reviewRating: Double?,
    @SerialName("reply_count") private val replyCount: Int?,
    private val replies: List<CommentDto>?,
    @SerialName("is_pinned") private val isPinned: Boolean?,
    @SerialName("media_urls") private val mediaUrls: List<String>?,
    @SerialName("gif_url") private val gifUrl: String?,
) {
    @Serializable
    class UserDto(
        val username: String?,
        @SerialName("profile_picture_url") val profilePictureUrl: String?,
    )

    fun toComment(): Comment = Comment(
        id = id.content,
        body = body(),
        author = user?.username ?: "Anonymous",
        avatarUrl = user?.profilePictureUrl?.ifBlank { null },
        postedAt = Instant.tryParse(createdAt),
        likes = upvotes,
        dislikes = downvotes,
        rating = reviewRating?.let { Comment.Rating(it, 10.0) },
        replyCount = replyCount ?: 0,
        replies = replies.orEmpty().map { it.toComment() },
        pinned = isPinned == true,
    )

    private fun body() = buildString {
        append(Entities.escape(content.orEmpty()).replace("\n", "<br>"))
        (mediaUrls.orEmpty() + listOfNotNull(gifUrl)).distinct().forEach {
            append("<br><img src=\"").append(Entities.escape(it)).append("\">")
        }
    }
}

@Serializable
class SeriesDto(val series: IdDto)

@Serializable
class IdDto(val id: JsonPrimitive)

@Serializable
class ChapterIdDto(val id: JsonPrimitive, private val number: Float) {
    val numberText get() = number.toString().removeSuffix(".0")
}
