package eu.kanade.tachiyomi.extension.all.webtoons

import kotlinx.serialization.Serializable
import org.jsoup.nodes.Entities

@Serializable
class CommentFeed(
    private val key: String,
    private val label: String,
    private val scopes: List<String>,
    private val lazyReplies: Boolean,
)

@Serializable
class CommentRequest(
    val chapter: Entry,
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
    private val badge: String?,
    private val postedAt: Long,
    private val likes: Int,
    private val dislikes: Int,
    private val replyCount: Int,
    private val pinned: Boolean,
    private val deleted: Boolean,
)

@Serializable
class PostsDto(
    private val posts: List<PostDto>,
    private val tops: List<PostDto> = emptyList(),
    private val pagination: PaginationDto,
    private val activeRootPostCount: Int?,
) {
    @Serializable
    class PaginationDto(val next: String?)

    // The most liked comments come apart from the rest, and again with every page
    fun toCommentPage(isFirstPage: Boolean) = CommentPage(
        comments = (if (isFirstPage) tops + posts else posts).distinctBy { it.id }.map { it.toComment() },
        hasNextPage = pagination.next != null,
        nextCursor = pagination.next,
        total = activeRootPostCount,
    )
}

@Serializable
class PostDto(
    val id: String,
    private val body: String,
    private val createdAt: Long,
    private val createdBy: AuthorDto,
    private val isPinned: Boolean,
    private val activeChildPostCount: Int,
    private val settings: SettingsDto,
    private val sectionGroup: SectionGroupDto,
    private val reactions: List<ReactionDto>,
) {
    @Serializable
    class AuthorDto(val name: String, val isCreator: Boolean)

    @Serializable
    class SettingsDto(val spoilerFilter: String)

    @Serializable
    class SectionGroupDto(val sections: List<SectionDto> = emptyList())

    @Serializable
    class SectionDto(val data: DataDto) {
        // A GIF has a rendering, a sticker a domain and path, and a linked title its info
        @Serializable
        class DataDto(
            private val rendering: ImageDto?,
            private val domain: String?,
            private val path: String?,
            private val info: TitleDto?,
        ) {
            fun toHtml(): String? {
                val image = rendering?.url ?: path?.let { domain + it }
                return when {
                    image != null -> "<img src=\"${Entities.escape(image)}\">"
                    info != null -> Entities.escape(info.name)
                    else -> null
                }
            }
        }

        @Serializable
        class ImageDto(val url: String)

        @Serializable
        class TitleDto(val name: String)
    }

    @Serializable
    class ReactionDto(val emotions: List<EmotionDto> = emptyList()) {
        @Serializable
        class EmotionDto(val emotionId: String, val count: Int)
    }

    fun toComment() = Comment(
        id = id,
        body = toHtml(),
        author = createdBy.name,
        badge = "Creator".takeIf { createdBy.isCreator },
        postedAt = createdAt,
        likes = countOf("like"),
        dislikes = countOf("dislike"),
        replyCount = activeChildPostCount,
        pinned = isPinned,
        // The site empties a comment it hides
        deleted = body.isEmpty() && sectionGroup.sections.isEmpty(),
    )

    private fun countOf(emotion: String) = reactions.flatMap { it.emotions }.find { it.emotionId == emotion }?.count ?: 0

    private fun toHtml(): String {
        val text = Entities.escape(body).replace("\n", "<br>")
        val attachments = sectionGroup.sections.mapNotNull { it.data.toHtml() }
        val html = (listOf(text).filter { it.isNotEmpty() } + attachments).joinToString("<br>")
        return if (settings.spoilerFilter == "ON") "<span class=\"spoiler\">$html</span>" else html
    }
}
